package org.admany.lc2h.worldgen.cleanup;

import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.admany.lc2h.LC2H;

import java.util.concurrent.atomic.AtomicLong;

public final class FloatingIslandDryRun {
    public static final boolean ENABLED = "dryrun".equalsIgnoreCase(System.getProperty("lc2h.floating.islands", "off"));
    private static final int MAX_COMPONENT = Math.max(64, Integer.getInteger("lc2h.floating.islands.max", 4096));
    private static final int LOG_LIMIT = Math.max(0, Integer.getInteger("lc2h.floating.islands.log", 40));
    private static final AtomicLong CHUNKS = new AtomicLong();
    private static final AtomicLong COMPONENTS = new AtomicLong();
    private static final AtomicLong GROUNDED = new AtomicLong();
    private static final AtomicLong TRUNCATED = new AtomicLong();
    private static final AtomicLong ORPHANS = new AtomicLong();
    private static final AtomicLong ORPHAN_BLOCKS = new AtomicLong();
    private static final AtomicLong NANOS = new AtomicLong();

    private static final int[][] DIRS = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};

    private FloatingIslandDryRun() {
    }

    public static String diagnostics() {
        return "islands{chunks=" + CHUNKS.get() + " components=" + COMPONENTS.get() + " grounded=" + GROUNDED.get()
            + " truncated=" + TRUNCATED.get() + " orphanComponents=" + ORPHANS.get() + " orphanBlocks=" + ORPHAN_BLOCKS.get()
            + " ms=" + (NANOS.get() / 1_000_000L) + "}";
    }

    private static boolean isTree(BlockState state) {
        return state.is(BlockTags.LOGS) || state.is(BlockTags.LEAVES);
    }

    public static void scan(ServerLevel level, LevelChunk chunk) {
        if (!ENABLED || level == null || chunk == null) {
            return;
        }
        long start = System.nanoTime();
        CHUNKS.incrementAndGet();
        try {
            LongOpenHashSet visited = new LongOpenHashSet();
            BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
            int minY = level.getMinBuildHeight();
            int baseX = chunk.getPos().getMinBlockX();
            int baseZ = chunk.getPos().getMinBlockZ();
            var sections = chunk.getSections();
            for (int si = 0; si < sections.length; si++) {
                var section = sections[si];
                if (section == null || section.hasOnlyAir() || !section.getStates().maybeHas(FloatingIslandDryRun::isTree)) {
                    continue;
                }
                int baseY = minY + si * 16;
                for (int y = 0; y < 16; y++) {
                    for (int z = 0; z < 16; z++) {
                        for (int x = 0; x < 16; x++) {
                            BlockState state = section.getStates().get(x, y, z);
                            if (!isTree(state)) {
                                continue;
                            }
                            long packed = BlockPos.asLong(baseX + x, baseY + y, baseZ + z);
                            if (visited.contains(packed)) {
                                continue;
                            }
                            evaluate(level, packed, visited, cursor);
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        } finally {
            NANOS.addAndGet(System.nanoTime() - start);
        }
    }

    private static void evaluate(ServerLevel level, long startPacked, LongOpenHashSet visited, BlockPos.MutableBlockPos cursor) {
        COMPONENTS.incrementAndGet();
        LongArrayFIFOQueue queue = new LongArrayFIFOQueue();
        queue.enqueue(startPacked);
        visited.add(startPacked);
        int size = 0;
        boolean grounded = false;
        boolean truncated = false;
        long sample = startPacked;
        while (!queue.isEmpty()) {
            long packed = queue.dequeueLong();
            size++;
            if (size > MAX_COMPONENT) {
                truncated = true;
                break;
            }
            int px = BlockPos.getX(packed);
            int py = BlockPos.getY(packed);
            int pz = BlockPos.getZ(packed);
            for (int[] d : DIRS) {
                int nx = px + d[0];
                int ny = py + d[1];
                int nz = pz + d[2];
                if (ny < level.getMinBuildHeight() || ny >= level.getMaxBuildHeight()) {
                    continue;
                }
                LevelChunk neighborChunk = level.getChunkSource().getChunkNow(nx >> 4, nz >> 4);
                if (neighborChunk == null) {
                    truncated = true;
                    continue;
                }
                cursor.set(nx, ny, nz);
                BlockState neighbor = neighborChunk.getBlockState(cursor);
                if (isTree(neighbor)) {
                    long np = BlockPos.asLong(nx, ny, nz);
                    if (visited.add(np)) {
                        queue.enqueue(np);
                    }
                    continue;
                }
                if (!neighbor.isAir() && neighbor.getFluidState().isEmpty()
                    && !neighbor.getCollisionShape(level, cursor).isEmpty()) {
                    grounded = true;
                }
            }
        }
        if (truncated) {
            TRUNCATED.incrementAndGet();
            return;
        }
        if (grounded) {
            GROUNDED.incrementAndGet();
            return;
        }
        long count = ORPHANS.incrementAndGet();
        ORPHAN_BLOCKS.addAndGet(size);
        if (count <= LOG_LIMIT) {
            LC2H.LOGGER.warn("[LC2H] ISLAND_DRYRUN orphan tree component size={} at {},{},{}", size,
                BlockPos.getX(sample), BlockPos.getY(sample), BlockPos.getZ(sample));
        }
    }
}
