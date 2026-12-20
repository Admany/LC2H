package org.admany.lc2h.worldgen.cleanup;

import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DeadBushBlock;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.FlowerBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.MultifaceBlock;
import net.minecraft.world.level.block.MushroomBlock;
import net.minecraft.world.level.block.SaplingBlock;
import net.minecraft.world.level.block.SeagrassBlock;
import net.minecraft.world.level.block.SweetBerryBushBlock;
import net.minecraft.world.level.block.TallGrassBlock;
import net.minecraft.world.level.block.TallSeagrassBlock;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.VineBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.admany.lc2h.LC2H;
import org.admany.lc2h.config.ConfigManager;
import org.admany.lc2h.util.runtime.Lc2hRuntimeModes;
import org.admany.lc2h.util.chunk.ChunkPostProcessor;

import java.util.IdentityHashMap;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.LongAdder;

public final class VineClusterCleaner {
    private enum AttachmentFamily {
        NONE,
        VINE,
        CAVE_VINES,
        TWISTING_VINES,
        WEEPING_VINES,
        HANGING_ROOTS,
        CONFIGURED_VEGETATION
    }

    private static final int LEAF_COMPONENT_LIMIT = 2048;
    private static final int COMPONENT_LIMIT = Math.max(256, Integer.getInteger("lc2h.vine.component_limit", 4096));
    private static final byte PENDING = 1;
    private static final byte KEPT_SUPPORTED = 2;
    private static final byte KEPT_UNDECIDED = 3;
    private static final int REMOVE_FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
    private static final Direction[] ALL_DIRECTIONS = Direction.values();
    private static final BlockState AIR = Blocks.AIR.defaultBlockState();

    private static final ConcurrentHashMap<Block, AttachmentFamily> FAMILY_CACHE = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<Block, Boolean> TREE_DECORATION = new ConcurrentHashMap<>();
    private static volatile Set<String> familyCacheIds = Set.of();

    private static final LongAdder CHUNKS = new LongAdder();
    private static final LongAdder CHUNKS_WITH_CANDIDATES = new LongAdder();
    private static final LongAdder CANDIDATES = new LongAdder();
    private static final LongAdder COMPONENTS = new LongAdder();
    private static final LongAdder COMPONENTS_REMOVED = new LongAdder();
    private static final LongAdder COMPONENTS_SUPPORTED = new LongAdder();
    private static final LongAdder COMPONENTS_UNDECIDED = new LongAdder();
    private static final LongAdder BLOCKS_REMOVED = new LongAdder();
    private static final LongAdder REMOVE_REJECTED = new LongAdder();
    private static final LongAdder FAILURES = new LongAdder();
    private static final LongAdder PHASE_COLLECT_NS = new LongAdder();
    private static final LongAdder[] REMOVED_BY_FAMILY = newCounters(AttachmentFamily.values().length);
    private static final LongAdder TIME_NS = new LongAdder();
    private static final AtomicLong MAX_NS = new AtomicLong();

    private VineClusterCleaner() {
    }

    private static LongAdder[] newCounters(int count) {
        LongAdder[] counters = new LongAdder[count];
        for (int i = 0; i < count; i++) {
            counters[i] = new LongAdder();
        }
        return counters;
    }

    public static boolean isFloatingCleanupEnabled() {
        return ConfigManager.ENABLE_FLOATING_VEGETATION_REMOVAL;
    }

    public static void initialize(net.minecraft.server.MinecraftServer server) {
        VineAudit.start(server);
    }

    public static void shutdown() {
        FAMILY_CACHE.clear();
        KIND_CACHE.clear();
        BORDER_CANDIDATES.clear();
        familyCacheIds = Set.of();
    }

    public static void cleanDecoratedChunk(WorldGenRegion region, ChunkAccess center) {
        if (region == null || center == null || !isFloatingCleanupEnabled() || Lc2hRuntimeModes.anyParityAutorun()) {
            return;
        }
        long started = CPU.getCurrentThreadCpuTime();
        try {
            clean(region, center);
        } catch (Throwable failure) {
            FAILURES.increment();
            if (FAILURES.sum() == 1L) {
                LC2H.LOGGER.warn("[LC2H] Vine cleanup failed for chunk {}", center.getPos(), failure);
            }
        } finally {
            long elapsed = CPU.getCurrentThreadCpuTime() - started;
            CHUNKS.increment();
            TIME_NS.add(elapsed);
            long max;
            while (elapsed > (max = MAX_NS.get()) && !MAX_NS.compareAndSet(max, elapsed)) {
            }
        }
    }

    private static final class Window {
        final WorldGenRegion region;
        final ChunkAccess[] chunks = new ChunkAccess[9];
        final int centerX;
        final int centerZ;
        final int minY;
        final int maxY;
        final BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        final BlockPos.MutableBlockPos support = new BlockPos.MutableBlockPos();

        Window(WorldGenRegion region, ChunkAccess center) {
            this.region = region;
            this.centerX = center.getPos().x;
            this.centerZ = center.getPos().z;
            this.minY = center.getMinBuildHeight();
            this.maxY = center.getMaxBuildHeight();
            for (int dz = -1; dz <= 1; dz++) {
                for (int dx = -1; dx <= 1; dx++) {
                    int index = (dz + 1) * 3 + dx + 1;
                    if (dx == 0 && dz == 0) {
                        chunks[index] = center;
                    } else if (region.hasChunk(centerX + dx, centerZ + dz)) {
                        chunks[index] = region.getChunk(centerX + dx, centerZ + dz);
                    }
                }
            }
        }

        ChunkAccess chunkAt(int blockX, int blockZ) {
            int dx = (blockX >> 4) - centerX + 1;
            int dz = (blockZ >> 4) - centerZ + 1;
            if (dx < 0 || dx > 2 || dz < 0 || dz > 2) {
                return null;
            }
            return chunks[dz * 3 + dx];
        }

        BlockState state(int x, int y, int z) {
            if (y < minY || y >= maxY) {
                return AIR;
            }
            ChunkAccess chunk = chunkAt(x, z);
            return chunk == null ? null : chunk.getBlockState(cursor.set(x, y, z));
        }
    }

    private static void clean(WorldGenRegion region, ChunkAccess center) {
        long phase0 = CPU.getCurrentThreadCpuTime();
        Window window = new Window(region, center);
        IdentityHashMap<BlockState, Boolean> memo = new IdentityHashMap<>();
        LongArrayList starts = new LongArrayList();
        LongArrayList leafStarts = new LongArrayList();
        LongArrayList leafBorder = new LongArrayList();
        refreshFamilyCache();
        scanFloaters(window, region, center, leafStarts, leafBorder);
        collectStarts(center, memo, starts, 0, 16, 0, 16);
        LongArrayList border = new LongArrayList(leafBorder);
        for (int i = 0; i < starts.size(); i++) {
            long packed = starts.getLong(i);
            int lx = BlockPos.getX(packed) & 15;
            int lz = BlockPos.getZ(packed) & 15;
            if (lx == 0 || lx == 15 || lz == 0 || lz == 15) {
                border.add(packed);
            }
        }
        if (border.isEmpty()) {
            BORDER_CANDIDATES.remove(center.getPos().toLong());
        } else {
            if (BORDER_CANDIDATES.size() >= BORDER_LIMIT) {
                BORDER_CANDIDATES.clear();
            }
            BORDER_CANDIDATES.put(center.getPos().toLong(), border.toLongArray());
        }
        for (int i = 0; i < window.chunks.length; i++) {
            ChunkAccess chunk = window.chunks[i];
            if (chunk == null || i == 4 || !chunk.getStatus().isOrAfter(ChunkStatus.FEATURES)) {
                continue;
            }
            long[] saved = BORDER_CANDIDATES.get(chunk.getPos().toLong());
            if (saved == null) {
                continue;
            }
            int dx = i % 3 - 1;
            int dz = i / 3 - 1;
            for (long packed : saved) {
                int lx = BlockPos.getX(packed) & 15;
                int lz = BlockPos.getZ(packed) & 15;
                if ((dx == 0 || lx == (dx < 0 ? 15 : 0)) && (dz == 0 || lz == (dz < 0 ? 15 : 0))) {
                    BORDER_RECHECKED.increment();
                    starts.add(packed);
                    leafStarts.add(packed);
                }
            }
        }
        cleanLeaves(window, region, center, leafStarts);
        long phase1 = CPU.getCurrentThreadCpuTime();
        PHASE_COLLECT_NS.add(phase1 - phase0);
        if (starts.isEmpty()) {
            return;
        }        CHUNKS_WITH_CANDIDATES.increment();
        CANDIDATES.add(starts.size());

        Long2ByteOpenHashMap visited = new Long2ByteOpenHashMap(Math.max(16, starts.size() * 2));
        LongArrayList component = new LongArrayList();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int s = 0; s < starts.size(); s++) {
            long start = starts.getLong(s);
            if (visited.containsKey(start)) {
                continue;
            }
            AttachmentFamily family = attachmentFamily(
                window.state(BlockPos.getX(start), BlockPos.getY(start), BlockPos.getZ(start)));
            if (family == null) {
                continue;
            }
            visited.put(start, PENDING);
            component.clear();
            component.add(start);
            boolean complete = true;
            boolean supported = false;
            boolean blockedByUndecided = false;
            Direction[] connections = connectionDirections(family);
            for (int head = 0; head < component.size() && !supported; head++) {
                if (component.size() > COMPONENT_LIMIT) {
                    complete = false;
                    break;
                }
                long current = component.getLong(head);
                int cx = BlockPos.getX(current);
                int cy = BlockPos.getY(current);
                int cz = BlockPos.getZ(current);
                BlockState currentState = window.state(cx, cy, cz);
                if (currentState == null) {
                    complete = false;
                    continue;
                }
                Boolean external = hasExternalSupport(window, cx, cy, cz, currentState, family);
                if (external == null) {
                    complete = false;
                } else if (external) {
                    supported = true;
                    break;
                }
                for (Direction direction : connections) {
                    int nx = cx + direction.getStepX();
                    int ny = cy + direction.getStepY();
                    int nz = cz + direction.getStepZ();
                    BlockState neighbor = window.state(nx, ny, nz);
                    if (neighbor == null) {
                        complete = false;
                        continue;
                    }
                    if (attachmentFamily(neighbor) != family) {
                        continue;
                    }
                    long packed = BlockPos.asLong(nx, ny, nz);
                    byte known = visited.get(packed);
                    if (known == 0) {
                        visited.put(packed, PENDING);
                        component.add(packed);
                    } else if (known == KEPT_SUPPORTED) {
                        supported = true;
                    } else if (known == KEPT_UNDECIDED) {
                        blockedByUndecided = true;
                    }
                }
            }
            COMPONENTS.increment();
            if (supported) {
                COMPONENTS_SUPPORTED.increment();
                markComponent(visited, component, KEPT_SUPPORTED);
            } else if (!complete || blockedByUndecided) {
                COMPONENTS_UNDECIDED.increment();
                markComponent(visited, component, KEPT_UNDECIDED);
            } else {
                COMPONENTS_REMOVED.increment();
                REMOVED_BY_FAMILY[family.ordinal()].add(component.size());
                for (int i = 0; i < component.size(); i++) {
                    long packed = component.getLong(i);
                    pos.set(BlockPos.getX(packed), BlockPos.getY(packed), BlockPos.getZ(packed));
                    if (region.setBlock(pos, AIR, REMOVE_FLAGS)) {
                        BLOCKS_REMOVED.increment();
                    } else {
                        REMOVE_REJECTED.increment();
                    }
                }
            }
        }
    }

    static {
    }

    private static String floaterBreakdown() {
        return " floaters{ground=" + FLOATER_REMOVED[0].sum() + " tall=" + FLOATER_REMOVED[1].sum()
            + " leaves=" + FLOATER_REMOVED[2].sum() + " leafComponents=" + LEAF_COMPONENTS.sum()
            + " leafUndecided=" + LEAF_UNDECIDED.sum() + " borderRechecked=" + BORDER_RECHECKED.sum() + "}";
    }

    private static byte floaterKind(BlockState state) {
        Byte cached = KIND_CACHE.get(state);
        if (cached != null) {
            return cached;
        }
        byte kind = K_NONE;
        Block block = state.getBlock();
        if (block instanceof LeavesBlock) {
            if (!state.getValue(LeavesBlock.PERSISTENT) && state.getValue(LeavesBlock.DISTANCE) >= 7) {
                kind = K_LEAF;
            }
        } else if (block instanceof TallSeagrassBlock || block instanceof SeagrassBlock
            || block instanceof net.minecraft.world.level.block.MangrovePropaguleBlock) {
            kind = K_NONE;
        } else if (block instanceof DoublePlantBlock) {
            kind = K_DOUBLE;
        } else if (block instanceof TallGrassBlock || block instanceof FlowerBlock || block instanceof DeadBushBlock
            || block instanceof MushroomBlock || block instanceof SaplingBlock || block instanceof SweetBerryBushBlock
            || block == Blocks.SNOW || block == Blocks.MOSS_CARPET) {
            kind = K_GROUND;
        }
        KIND_CACHE.put(state, kind);
        return kind;
    }

    private static void scanFloaters(Window window, WorldGenRegion region, ChunkAccess chunk,
                                     LongArrayList leafStarts, LongArrayList leafBorder) {
        if (rawFailed) {
            return;
        }
        LevelChunkSection[] sections = chunk.getSections();
        int minSection = SectionPos.blockToSectionCoord(chunk.getMinBuildHeight());
        int baseX = chunk.getPos().getMinBlockX();
        int baseZ = chunk.getPos().getMinBlockZ();
        LongArrayList removals = new LongArrayList();
        byte[] removalKinds = null;
        for (int index = 0; index < sections.length; index++) {
            LevelChunkSection section = sections[index];
            if (section == null || section.hasOnlyAir()) {
                continue;
            }
            net.minecraft.util.BitStorage storage;
            BlockState[] values;
            try {
                Object data = RawAccess.DATA.invoke(section.getStates());
                storage = (net.minecraft.util.BitStorage) RawAccess.STORAGE.invoke(data);
                @SuppressWarnings("unchecked")
                net.minecraft.world.level.chunk.Palette<BlockState> palette =
                    (net.minecraft.world.level.chunk.Palette<BlockState>) RawAccess.PALETTE.invoke(data);
                int size = palette.getSize();
                values = new BlockState[size];
                for (int id = 0; id < size; id++) {
                    values[id] = palette.valueFor(id);
                }
            } catch (Throwable failure) {
                rawFailed = true;
                return;
            }
            byte[] kinds = new byte[values.length];
            boolean[] air = new boolean[values.length];
            boolean any = false;
            for (int id = 0; id < values.length; id++) {
                BlockState value = values[id];
                if (value == null) {
                    continue;
                }
                air[id] = value.isAir();
                kinds[id] = floaterKind(value);
                any |= kinds[id] != K_NONE;
            }
            if (!any) {
                continue;
            }
            int baseY = SectionPos.sectionToBlockCoord(minSection + index);
            for (int i = 0; i < 4096; i++) {
                int id = storage.get(i);
                if (id >= kinds.length || kinds[id] == K_NONE) {
                    continue;
                }
                int x = i & 15;
                int z = (i >> 4) & 15;
                int y = i >> 8;
                int wx = baseX + x;
                int wy = baseY + y;
                int wz = baseZ + z;
                byte kind = kinds[id];
                if (kind == K_LEAF) {
                    long packed = BlockPos.asLong(wx, wy, wz);
                    leafStarts.add(packed);
                    if (x == 0 || x == 15 || z == 0 || z == 15) {
                        leafBorder.add(packed);
                    }
                    continue;
                }
                boolean belowAir;
                BlockState belowState = null;
                if (y > 0) {
                    int belowId = storage.get(i - 256);
                    belowAir = belowId < air.length && air[belowId];
                    if (kind == K_DOUBLE) {
                        belowState = belowId < values.length ? values[belowId] : null;
                    }
                } else {
                    belowState = window.state(wx, wy - 1, wz);
                    belowAir = belowState != null && belowState.isAir();
                }
                if (kind == K_GROUND) {
                    if (belowAir) {
                        removals.add(BlockPos.asLong(wx, wy, wz));
                    }
                    continue;
                }
                BlockState self = values[id];
                if (self.getValue(DoublePlantBlock.HALF) == DoubleBlockHalf.LOWER) {
                    if (belowAir) {
                        removals.add(BlockPos.asLong(wx, wy, wz));
                        removals.add(BlockPos.asLong(wx, wy + 1, wz));
                    }
                } else if (belowState == null || belowState.getBlock() != self.getBlock()) {
                    removals.add(BlockPos.asLong(wx, wy, wz));
                }
            }
        }
        if (removals.isEmpty()) {
            return;
        }
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int i = 0; i < removals.size(); i++) {
            long packed = removals.getLong(i);
            pos.set(BlockPos.getX(packed), BlockPos.getY(packed), BlockPos.getZ(packed));
            BlockState current = window.state(pos.getX(), pos.getY(), pos.getZ());
            if (current == null || floaterKind(current) == K_NONE || floaterKind(current) == K_LEAF) {
                continue;
            }
            byte kind = floaterKind(current);
            sample("ground", window, pos.getX(), pos.getY(), pos.getZ(), current);
            if (region.setBlock(pos, AIR, REMOVE_FLAGS)) {
                FLOATER_REMOVED[kind == K_GROUND ? 0 : 1].increment();
            } else {
                REMOVE_REJECTED.increment();
            }
        }
    }

    private static void cleanLeaves(Window window, WorldGenRegion region, ChunkAccess center, LongArrayList starts) {
        if (starts.isEmpty()) {
            return;
        }
        Long2ByteOpenHashMap visited = new Long2ByteOpenHashMap(Math.max(16, starts.size() * 2));
        LongArrayList component = new LongArrayList();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int s = 0; s < starts.size(); s++) {
            long start = starts.getLong(s);
            if (visited.containsKey(start)) {
                continue;
            }
            BlockState startState = window.state(BlockPos.getX(start), BlockPos.getY(start), BlockPos.getZ(start));
            if (startState == null || floaterKind(startState) != K_LEAF) {
                continue;
            }
            visited.put(start, PENDING);
            component.clear();
            component.add(start);
            boolean complete = true;
            boolean supported = false;
            for (int head = 0; head < component.size() && !supported; head++) {
                if (component.size() > LEAF_COMPONENT_LIMIT) {
                    complete = false;
                    break;
                }
                long current = component.getLong(head);
                int cx = BlockPos.getX(current);
                int cy = BlockPos.getY(current);
                int cz = BlockPos.getZ(current);
                for (Direction direction : ALL_DIRECTIONS) {
                    int nx = cx + direction.getStepX();
                    int ny = cy + direction.getStepY();
                    int nz = cz + direction.getStepZ();
                    BlockState neighbor = window.state(nx, ny, nz);
                    if (neighbor == null) {
                        complete = false;
                        continue;
                    }
                    ChunkAccess neighborChunk = window.chunkAt(nx, nz);
                    if (neighborChunk != center && neighborChunk != null
                        && !neighborChunk.getStatus().isOrAfter(ChunkStatus.FEATURES)) {
                        complete = false;
                        continue;
                    }
                    if (neighbor.getBlock() instanceof LeavesBlock) {
                        if (neighbor.getValue(LeavesBlock.PERSISTENT)) {
                            supported = true;
                            break;
                        }
                        long packed = BlockPos.asLong(nx, ny, nz);
                        byte known = visited.get(packed);
                        if (known == 0) {
                            visited.put(packed, PENDING);
                            component.add(packed);
                        } else if (known == KEPT_SUPPORTED) {
                            supported = true;
                            break;
                        }
                        continue;
                    }
                    if (neighbor.isAir() || neighbor.canBeReplaced() || attachmentFamily(neighbor) != null) {
                        continue;
                    }
                    supported = true;
                    break;
                }
            }
            LEAF_COMPONENTS.increment();
            if (supported) {
                markComponent(visited, component, KEPT_SUPPORTED);
            } else if (!complete) {
                LEAF_UNDECIDED.increment();
                markComponent(visited, component, KEPT_UNDECIDED);
            } else {
                sample("leaf(" + component.size() + ")", window, BlockPos.getX(start), BlockPos.getY(start), BlockPos.getZ(start), startState);
                for (int i = 0; i < component.size(); i++) {
                    long packed = component.getLong(i);
                    pos.set(BlockPos.getX(packed), BlockPos.getY(packed), BlockPos.getZ(packed));
                    if (region.setBlock(pos, AIR, REMOVE_FLAGS)) {
                        FLOATER_REMOVED[2].increment();
                    } else {
                        REMOVE_REJECTED.increment();
                    }
                }
            }
        }
    }
    private static final boolean SAMPLE = Boolean.getBoolean("lc2h.vine.sample");
    private static final int SAMPLE_EVERY = Math.max(1, Integer.getInteger("lc2h.vine.sampleEvery", 40));
    private static final java.util.concurrent.atomic.AtomicInteger SAMPLED = new java.util.concurrent.atomic.AtomicInteger();

    private static void sample(String label, Window window, int x, int y, int z, BlockState state) {
        if (!SAMPLE || (SAMPLED.incrementAndGet() - 1) % SAMPLE_EVERY != 0 || SAMPLED.get() > 400) {
            return;
        }
        LC2H.LOGGER.warn("[LC2H] FLOATER_SAMPLE {} at ({},{},{}) {} below={} above={} n={} s={} e={} w={}", label, x, y, z, state,
            window.state(x, y - 1, z), window.state(x, y + 1, z), window.state(x, y, z - 1),
            window.state(x, y, z + 1), window.state(x + 1, y, z), window.state(x - 1, y, z));
    }
    private static void markComponent(Long2ByteOpenHashMap visited, LongArrayList component, byte status) {
        for (int i = 0; i < component.size(); i++) {
            visited.put(component.getLong(i), status);
        }
    }
    private static void collectStarts(ChunkAccess chunk,
                                      IdentityHashMap<BlockState, Boolean> memo,
                                      LongArrayList out) {
        collectStarts(chunk, memo, out, 0, 16, 0, 16);
    }

    private static void collectStarts(ChunkAccess chunk,
                                      IdentityHashMap<BlockState, Boolean> memo,
                                      LongArrayList out,
                                      int minX, int maxX, int minZ, int maxZ) {
        java.util.function.Predicate<BlockState> candidate = state -> {
            Boolean known = memo.get(state);
            if (known == null) {
                known = attachmentFamily(state) != null;
                memo.put(state, known);
            }
            return known;
        };
        LevelChunkSection[] sections = chunk.getSections();
        int minSection = SectionPos.blockToSectionCoord(chunk.getMinBuildHeight());
        int baseX = chunk.getPos().getMinBlockX();
        int baseZ = chunk.getPos().getMinBlockZ();
        boolean full = minX == 0 && maxX == 16 && minZ == 0 && maxZ == 16;
        for (int index = 0; index < sections.length; index++) {
            LevelChunkSection section = sections[index];
            if (section == null || section.hasOnlyAir()) {
                continue;
            }
            var states = section.getStates();
            if (!states.maybeHas(candidate)) {
                continue;
            }
            int baseY = SectionPos.sectionToBlockCoord(minSection + index);
            if (scanRaw(states, candidate, out, baseX, baseY, baseZ, minX, maxX, minZ, maxZ, full)) {
                continue;
            }
            for (int y = 0; y < 16; y++) {
                for (int z = minZ; z < maxZ; z++) {
                    for (int x = minX; x < maxX; x++) {
                        if (candidate.test(states.get(x, y, z))) {
                            out.add(BlockPos.asLong(baseX + x, baseY + y, baseZ + z));
                        }
                    }
                }
            }
        }
    }

    private static final java.lang.management.ThreadMXBean CPU = java.lang.management.ManagementFactory.getThreadMXBean();
    private static final ConcurrentHashMap<Long, long[]> BORDER_CANDIDATES = new ConcurrentHashMap<>();
    private static final int BORDER_LIMIT = 8192;
    private static final LongAdder BORDER_RECHECKED = new LongAdder();
    private static final LongAdder[] FLOATER_REMOVED = {new LongAdder(), new LongAdder(), new LongAdder()};
    private static final LongAdder LEAF_UNDECIDED = new LongAdder();
    private static final LongAdder LEAF_COMPONENTS = new LongAdder();
    private static final byte K_NONE = 0;
    private static final byte K_GROUND = 1;
    private static final byte K_DOUBLE = 2;
    private static final byte K_LEAF = 3;
    private static final ConcurrentHashMap<BlockState, Byte> KIND_CACHE = new ConcurrentHashMap<>();
    private static volatile boolean rawFailed;

    private static final class RawAccess {
        static final java.lang.invoke.MethodHandle DATA;
        static final java.lang.invoke.MethodHandle STORAGE;
        static final java.lang.invoke.MethodHandle PALETTE;

        static {
            try {
                var lookup = java.lang.invoke.MethodHandles.lookup();
                java.lang.reflect.Field dataField = null;
                for (java.lang.reflect.Field field : net.minecraft.world.level.chunk.PalettedContainer.class.getDeclaredFields()) {
                    if (field.getType().getName().endsWith("PalettedContainer$Data")) {
                        dataField = field;
                        break;
                    }
                }
                Class<?> dataClass = dataField.getType();
                java.lang.reflect.Field storageField = null;
                java.lang.reflect.Field paletteField = null;
                for (java.lang.reflect.Field field : dataClass.getDeclaredFields()) {
                    if (net.minecraft.util.BitStorage.class.isAssignableFrom(field.getType())) {
                        storageField = field;
                    } else if (net.minecraft.world.level.chunk.Palette.class.isAssignableFrom(field.getType())) {
                        paletteField = field;
                    }
                }
                dataField.setAccessible(true);
                storageField.setAccessible(true);
                paletteField.setAccessible(true);
                var objectGetter = java.lang.invoke.MethodType.methodType(Object.class, Object.class);
                DATA = lookup.unreflectGetter(dataField).asType(objectGetter);
                STORAGE = lookup.unreflectGetter(storageField).asType(objectGetter);
                PALETTE = lookup.unreflectGetter(paletteField).asType(objectGetter);            } catch (Throwable failure) {
                throw new ExceptionInInitializerError(failure);
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static boolean scanRaw(net.minecraft.world.level.chunk.PalettedContainer<BlockState> states,
                                   java.util.function.Predicate<BlockState> candidate,
                                   LongArrayList out,
                                   int baseX, int baseY, int baseZ,
                                   int minX, int maxX, int minZ, int maxZ, boolean full) {
        if (rawFailed) {
            return false;
        }
        try {
            Object data = RawAccess.DATA.invoke(states);
            net.minecraft.util.BitStorage storage = (net.minecraft.util.BitStorage) RawAccess.STORAGE.invoke(data);
            net.minecraft.world.level.chunk.Palette<BlockState> palette =
                (net.minecraft.world.level.chunk.Palette<BlockState>) RawAccess.PALETTE.invoke(data);
            int size = palette.getSize();
            boolean[] hit = new boolean[Math.max(size, 1)];
            boolean any = false;
            for (int id = 0; id < size; id++) {
                BlockState value = palette.valueFor(id);
                if (value != null && candidate.test(value)) {
                    hit[id] = true;
                    any = true;
                }
            }
            if (!any) {
                return true;
            }
            for (int i = 0; i < 4096; i++) {
                int id = storage.get(i);
                if (id >= hit.length || !hit[id]) {
                    continue;
                }
                int x = i & 15;
                int z = (i >> 4) & 15;
                if (!full && (x < minX || x >= maxX || z < minZ || z >= maxZ)) {
                    continue;
                }
                out.add(BlockPos.asLong(baseX + x, baseY + (i >> 8), baseZ + z));
            }
            return true;
        } catch (Throwable failure) {
            rawFailed = true;
            LC2H.LOGGER.warn("[LC2H] Raw palette scan unavailable, using slow path", failure);
            return false;
        }
    }
    private static Boolean hasExternalSupport(Window window,
                                              int x, int y, int z,
                                              BlockState state,
                                              AttachmentFamily family) {
        for (Direction direction : supportDirections(family)) {
            if (!hasAttachmentFace(state, family, direction)) {
                continue;
            }
            int nx = x + direction.getStepX();
            int ny = y + direction.getStepY();
            int nz = z + direction.getStepZ();
            BlockState neighbor = window.state(nx, ny, nz);
            if (neighbor == null) {
                return null;
            }
            if (family == AttachmentFamily.VINE && neighbor.is(BlockTags.LEAVES)) {
                return Boolean.TRUE;
            }
            if (neighbor.isAir() || neighbor.canBeReplaced() || neighbor.is(BlockTags.LEAVES)) {
                continue;
            }
            if (attachmentFamily(neighbor) != null || isTreeDecoration(neighbor)) {
                continue;
            }
            if (!isFaceSupported(window, nx, ny, nz, neighbor, direction)) {
                continue;
            }
            if (neighbor.is(BlockTags.LOGS) || neighbor.is(BlockTags.SAPLINGS)) {
                return Boolean.TRUE;
            }
            return Boolean.TRUE;
        }
        return Boolean.FALSE;
    }

    private static boolean isFaceSupported(Window window, int x, int y, int z, BlockState state, Direction direction) {
        try {
            return state.isFaceSturdy(window.region, window.support.set(x, y, z), direction.getOpposite());
        } catch (Throwable ignored) {
            return !state.isAir() && !state.canBeReplaced();
        }
    }

    private static boolean hasAttachmentFace(BlockState state, AttachmentFamily family, Direction direction) {
        if (family == AttachmentFamily.VINE && state.getBlock() instanceof VineBlock) {
            BooleanProperty property = VineBlock.PROPERTY_BY_DIRECTION.get(direction);
            return property != null && state.hasProperty(property) && state.getValue(property);
        }
        if (family == AttachmentFamily.CONFIGURED_VEGETATION && state.getBlock() instanceof MultifaceBlock) {
            return MultifaceBlock.hasFace(state, direction);
        }
        return true;
    }

    private static boolean isTreeDecoration(BlockState state) {
        return TREE_DECORATION.computeIfAbsent(state.getBlock(), VineClusterCleaner::classifyTreeDecoration);
    }

    private static boolean classifyTreeDecoration(Block block) {
        BlockState state = block.defaultBlockState();
        try {
            net.minecraft.resources.ResourceLocation key =
                net.minecraftforge.registries.ForgeRegistries.BLOCKS.getKey(state.getBlock());
            if (key == null || "minecraft".equals(key.getNamespace())) {
                return false;
            }
            String path = key.getPath();
            return path.contains("branch") || path.contains("twig")
                || path.contains("foliage") || path.contains("needles")
                || path.contains("frond");
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static void refreshFamilyCache() {
        Set<String> configuredIds = ConfigManager.floatingVegetationIds();
        if (configuredIds != familyCacheIds) {
            synchronized (FAMILY_CACHE) {
                if (configuredIds != familyCacheIds) {
                    FAMILY_CACHE.clear();
                    familyCacheIds = configuredIds;
                }
            }
        }
    }

    private static AttachmentFamily attachmentFamily(BlockState state) {
        if (state == null) {
            return null;
        }
        Block block = state.getBlock();
        AttachmentFamily family = FAMILY_CACHE.get(block);
        if (family == null) {
            AttachmentFamily classified = classify(state);
            family = classified == null ? AttachmentFamily.NONE : classified;
            FAMILY_CACHE.put(block, family);
        }
        return family == AttachmentFamily.NONE ? null : family;
    }

    private static AttachmentFamily classify(BlockState state) {
        if (state.is(Blocks.GLOW_LICHEN) || ChunkPostProcessor.isConfiguredFloatingVegetation(state)) {
            return AttachmentFamily.CONFIGURED_VEGETATION;
        }
        if (state.is(Blocks.VINE)) {
            return AttachmentFamily.VINE;
        }
        if (state.is(Blocks.CAVE_VINES) || state.is(Blocks.CAVE_VINES_PLANT)) {
            return AttachmentFamily.CAVE_VINES;
        }
        if (state.is(Blocks.TWISTING_VINES) || state.is(Blocks.TWISTING_VINES_PLANT)) {
            return AttachmentFamily.TWISTING_VINES;
        }
        if (state.is(Blocks.WEEPING_VINES) || state.is(Blocks.WEEPING_VINES_PLANT)) {
            return AttachmentFamily.WEEPING_VINES;
        }
        if (state.is(Blocks.HANGING_ROOTS)) {
            return AttachmentFamily.HANGING_ROOTS;
        }
        return null;
    }

    private static final Direction[] VERTICAL = {Direction.UP, Direction.DOWN};
    private static final Direction[] UP_ONLY = {Direction.UP};
    private static final Direction[] DOWN_ONLY = {Direction.DOWN};
    private static final Direction[] VINE_SUPPORT = {
        Direction.UP, Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST
    };

    private static Direction[] connectionDirections(AttachmentFamily family) {
        return switch (family) {
            case NONE -> new Direction[0];
            case VINE, CONFIGURED_VEGETATION -> ALL_DIRECTIONS;
            case CAVE_VINES, TWISTING_VINES, WEEPING_VINES -> VERTICAL;
            case HANGING_ROOTS -> UP_ONLY;
        };
    }

    private static Direction[] supportDirections(AttachmentFamily family) {
        return switch (family) {
            case NONE -> new Direction[0];
            case VINE -> VINE_SUPPORT;
            case CAVE_VINES, WEEPING_VINES, HANGING_ROOTS -> UP_ONLY;
            case TWISTING_VINES -> DOWN_ONLY;
            case CONFIGURED_VEGETATION -> ALL_DIRECTIONS;
        };
    }

    public static String diagnostics() {
        long chunks = CHUNKS.sum();
        double avgMs = chunks == 0L ? 0.0D : TIME_NS.sum() / 1_000_000.0D / chunks;
        return "collectMs=" + PHASE_COLLECT_NS.sum() / 1_000_000L + " totalMs=" + TIME_NS.sum() / 1_000_000L + " mode=worldgen-thread mainThreadWork=none queue=none"
            + " chunks=" + chunks
            + " chunksWithCandidates=" + CHUNKS_WITH_CANDIDATES.sum()
            + " candidates=" + CANDIDATES.sum()
            + " components=" + COMPONENTS.sum()
            + " removedComponents=" + COMPONENTS_REMOVED.sum()
            + " supportedComponents=" + COMPONENTS_SUPPORTED.sum()
            + " undecidedComponents=" + COMPONENTS_UNDECIDED.sum()
            + " blocksRemoved=" + BLOCKS_REMOVED.sum() + familyBreakdown() + floaterBreakdown()
            + " removeRejected=" + REMOVE_REJECTED.sum()
            + " failures=" + FAILURES.sum()
            + " avgMs=" + String.format(java.util.Locale.ROOT, "%.4f", avgMs)
            + " maxMs=" + String.format(java.util.Locale.ROOT, "%.3f", MAX_NS.get() / 1_000_000.0D);
    }

    private static String familyBreakdown() {
        StringBuilder out = new StringBuilder(" byFamily{");
        for (AttachmentFamily family : AttachmentFamily.values()) {
            if (family != AttachmentFamily.NONE) {
                out.append(family.name().toLowerCase(java.util.Locale.ROOT)).append('=').append(REMOVED_BY_FAMILY[family.ordinal()].sum()).append(' ');
            }
        }
        return out.append('}').toString();
    }

}
