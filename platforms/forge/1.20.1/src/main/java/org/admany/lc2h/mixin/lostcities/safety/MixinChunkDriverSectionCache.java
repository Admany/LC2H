package org.admany.lc2h.mixin.lostcities.safety;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.BulkSectionAccess;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Arrays;
import java.util.function.Predicate;

@Mixin(targets = "mcjty.lostcities.worldgen.ChunkDriver$SectionCache", remap = false)
abstract class MixinChunkDriverSectionCache implements org.admany.lc2h.worldgen.lostcities.SectionCacheAirSkip {
    @Shadow @Final private int minY;
    @Shadow @Final private int maxY;
    @Shadow @Final private int cx;
    @Shadow @Final private int cz;
    @Shadow @Final private int[][] heightmap;

    @Unique private LevelAccessor lc2h$region;
    @Unique private ChunkAccess lc2h$chunk;
    @Unique private BlockState[][] lc2h$overlayStates;
    @Unique private long[][] lc2h$cachedCells;
    @Unique private int[] lc2h$cachedCounts;

    @Inject(method = "<init>", at = @At("RETURN"), remap = false)
    private void lc2h$cacheChunkSections(LevelAccessor region, int blockX, int blockZ, CallbackInfo ci) {
        lc2h$region = region;
        lc2h$initializeOverlayStates();
    }

    @Overwrite(remap = false)
    private BlockState get(BlockPos pos) {
        int y = pos.getY();
        int sectionIndex = (y - minY) >> 4;
        BlockState[][] overlays = lc2h$overlayStates;
        if (y < minY || y >= maxY || sectionIndex < 0 || overlays == null || sectionIndex >= overlays.length
            || (pos.getX() >> 4) != (cx >> 4) || (pos.getZ() >> 4) != (cz >> 4)) {
            return null;
        }

        int localX = pos.getX() & 15;
        int localY = y & 15;
        int localZ = pos.getZ() & 15;
        BlockState[] sectionOverlay = overlays[sectionIndex];
        BlockState pending = sectionOverlay == null ? null : sectionOverlay[(localX << 8) | (localY << 4) | localZ];
        if (pending != null) {
            return pending;
        }

        LevelAccessor region = lc2h$region;
        if (region == null) {
            return null;
        }
        ChunkAccess chunk = lc2h$chunk;
        if (chunk == null) {
            chunk = region.getChunk(cx >> 4, cz >> 4, ChunkStatus.EMPTY, false);
            lc2h$chunk = chunk;
        }
        BlockState state = chunk != null ? chunk.getBlockState(pos) : region.getBlockState(pos);
        int cellIndex = (localX << 8) | (localY << 4) | localZ;
        lc2h$section(sectionIndex)[cellIndex] = state;
        lc2h$markCellCached(sectionIndex, cellIndex);
        if (!state.isAir() && heightmap[localX][localZ] < y) {
            heightmap[localX][localZ] = y;
        } else if (state.isAir()) {
            fixHeightmapForAir(y, localX, localZ);
        }
        return state;
    }

    @Unique
    private static final boolean LC2H$VERIFY_AIR_SKIP = Boolean.getBoolean("lc2h.lc.airSkip.verify");
    @Unique
    private static final java.util.concurrent.atomic.AtomicLong LC2H$SKIP_CHECKED = new java.util.concurrent.atomic.AtomicLong();
    @Unique
    private static final java.util.concurrent.atomic.AtomicLong LC2H$SKIP_BAD = new java.util.concurrent.atomic.AtomicLong();

    @Override
    public int lc2h$airRunStart(int localX, int localZ, int y, int floor) {
        int start = lc2h$airRunStart0(localX, localZ, y, floor);
        if (LC2H$VERIFY_AIR_SKIP && start < y) {
            BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
            boolean bad = false;
            for (int yy = y; yy > start; yy--) {
                BlockState pending = lc2h$peek(yy, localX, localZ);
                BlockState state = pending != null ? pending
                    : lc2h$chunk.getBlockState(pos.set(cx + localX, yy, cz + localZ));
                if (!state.isAir()) {
                    bad = true;
                    break;
                }
            }
            long n = LC2H$SKIP_CHECKED.incrementAndGet();
            long b = bad ? LC2H$SKIP_BAD.incrementAndGet() : LC2H$SKIP_BAD.get();
            if (bad && b <= 10 || n % 20000 == 0) {
                org.apache.logging.log4j.LogManager.getLogger("LC2H").info(
                    "[LC2H] LC air skip verify: checked={} bad={}{}", n, b, bad ? " (BAD at column " + localX + "," + localZ + " y=" + y + "->" + start + ")" : "");
            }
        }
        return start;
    }

    @Unique
    private int lc2h$airRunStart0(int localX, int localZ, int y, int floor) {
        BlockState[][] overlays = lc2h$overlayStates;
        LevelAccessor region = lc2h$region;
        if (overlays == null || region == null) {
            return y;
        }
        ChunkAccess chunk = lc2h$chunk;
        if (chunk == null) {
            chunk = region.getChunk(cx >> 4, cz >> 4, ChunkStatus.EMPTY, false);
            if (chunk == null) {
                return y;
            }
            lc2h$chunk = chunk;
        }
        LevelChunkSection[] sections = chunk.getSections();
        int cur = Math.min(y, maxY - 1);
        if (cur != y) {
            return y;
        }
        int column = (localX << 8) | localZ;
        while (cur > floor) {
            int sectionIndex = (cur - minY) >> 4;
            if (sectionIndex < 0 || sectionIndex >= overlays.length || sectionIndex >= sections.length) {
                return cur;
            }
            LevelChunkSection section = sections[sectionIndex];
            if (section == null || !section.hasOnlyAir()) {
                return cur;
            }
            int sectionBottom = minY + (sectionIndex << 4);
            BlockState[] overlay = overlays[sectionIndex];
            if (overlay == null) {
                if (sectionBottom <= floor) {
                    return floor;
                }
                cur = sectionBottom - 1;
                continue;
            }
            for (int yy = cur; yy >= sectionBottom; yy--) {
                BlockState pending = overlay[column | ((yy & 15) << 4)];
                if (pending != null && !pending.isAir()) {
                    return Math.max(yy, floor);
                }
                if (yy <= floor) {
                    return floor;
                }
            }
            cur = sectionBottom - 1;
        }
        return Math.max(cur, floor);
    }

    @Unique
    private void lc2h$markCellCached(int sectionIndex, int cellIndex) {
        BlockState[][] overlays = lc2h$overlayStates;
        if (overlays == null || sectionIndex < 0 || sectionIndex >= overlays.length
            || cellIndex < 0 || cellIndex >= 4096) {
            return;
        }
        long[][] cached = lc2h$cachedCells;
        if (cached == null) {
            cached = new long[overlays.length][];
            lc2h$cachedCells = cached;
            lc2h$cachedCounts = new int[overlays.length];
        }
        long[] sectionCached = cached[sectionIndex];
        if (sectionCached == null) {
            sectionCached = new long[64];
            cached[sectionIndex] = sectionCached;
        }
        long mask = 1L << (cellIndex & 63);
        int wordIndex = cellIndex >>> 6;
        if ((sectionCached[wordIndex] & mask) == 0L) {
            sectionCached[wordIndex] |= mask;
            lc2h$cachedCounts[sectionIndex]++;
        }
    }

    @Overwrite(remap = false)
    private void put(BlockPos pos, BlockState state) {
        int y = pos.getY();
        int sectionIndex = (y - minY) >> 4;
        int localX = pos.getX() & 15;
        int localZ = pos.getZ() & 15;
        int cellIndex = (localX << 8) | ((y & 15) << 4) | localZ;
        BlockState[] section = lc2h$section(sectionIndex);
        if (section[cellIndex] == state) {
            return;
        }
        section[cellIndex] = state;
        lc2h$markCellCached(sectionIndex, cellIndex);
        if (!state.isAir()) {
            if (heightmap[localX][localZ] < y) {
                heightmap[localX][localZ] = y;
            }
        } else {
            fixHeightmapForAir(y, localX, localZ);
        }
    }

    @Overwrite(remap = false)
    private void putRange(int blockX, int blockZ, int fromY, int toY, BlockState state) {
        if (state == null) {
            return;
        }
        int localX = blockX & 15;
        int localZ = blockZ & 15;
        int changed = 0;
        boolean air = state.isAir();
        for (int y = fromY; y <= toY; y++) {
            int currentSection = (y - minY) >> 4;
            int currentCell = (localX << 8) | ((y & 15) << 4) | localZ;
            BlockState[] section = lc2h$section(currentSection);
            if (section[currentCell] != state) {
                section[currentCell] = state;
                lc2h$markCellCached(currentSection, currentCell);
                changed++;
            }
        }
        if (changed == 0) {
            return;
        }
        if (air) {
            fixHeightmapForAir(fromY, localX, localZ);
        } else if (heightmap[localX][localZ] < toY) {
            heightmap[localX][localZ] = toY;
        }
    }

    @Overwrite(remap = false)
    private void putRange(int blockX, int blockZ, int fromY, int toY, BlockState state,
                          Predicate<BlockState> predicate) {
        if (state == null) {
            return;
        }
        int localX = blockX & 15;
        int localZ = blockZ & 15;
        int changed = 0;
        boolean air = state.isAir();
        for (int y = fromY; y <= toY; y++) {
            int sectionIndex = (y - minY) >> 4;
            int cellIndex = (localX << 8) | ((y & 15) << 4) | localZ;
            BlockState[] section = lc2h$overlayStates[sectionIndex];
            BlockState oldState = section == null ? null : section[cellIndex];
            if (oldState != state && oldState != null && predicate.test(oldState)) {
                section[cellIndex] = state;
                lc2h$markCellCached(sectionIndex, cellIndex);
                changed++;
            }
        }
        if (changed == 0) {
            return;
        }
        if (air) {
            fixHeightmapForAir(fromY, localX, localZ);
        } else if (heightmap[localX][localZ] < toY) {
            heightmap[localX][localZ] = toY;
        }
    }

    @Overwrite(remap = false)
    private void fixHeightmapForAir(int y, int localX, int localZ) {
        int[] column = heightmap[localX];
        if (column[localZ] < y) {
            return;
        }
        int currentY = Math.max(column[localZ], y);
        while (currentY >= minY) {
            int sectionIndex = (currentY - minY) >> 4;
            BlockState[] section = lc2h$overlayStates[sectionIndex];
            if (section == null) {
                currentY = minY + (sectionIndex << 4) - 1;
                continue;
            }
            BlockState state = section[(localX << 8) | ((currentY & 15) << 4) | localZ];
            if (state != null && !state.isAir()) {
                column[localZ] = currentY;
                return;
            }
            currentY--;
        }
        column[localZ] = Integer.MIN_VALUE;
    }

    @Overwrite(remap = false)
    private void generate(BulkSectionAccess sectionAccess) {
        long[][] cached = lc2h$cachedCells;
        BlockState[][] overlays = lc2h$overlayStates;
        if (cached == null || overlays == null) {
            return;
        }
        for (int sectionIndex = 0; sectionIndex < cached.length; sectionIndex++) {
            long[] sectionCached = cached[sectionIndex];
            if (sectionCached == null) {
                continue;
            }
            int sectionY = minY + (sectionIndex << 4);
            LevelChunkSection target = sectionAccess.getSection(new BlockPos(cx, sectionY, cz));
            if (target == null) {
                throw new IllegalStateException("Missing target section " + sectionIndex);
            }
            BlockState[] states = overlays[sectionIndex];
            for (int wordIndex = 0; wordIndex < sectionCached.length; wordIndex++) {
                long bits = sectionCached[wordIndex];
                while (bits != 0L) {
                    int bit = Long.numberOfTrailingZeros(bits);
                    int cellIndex = (wordIndex << 6) + bit;
                    BlockState state = states[cellIndex];
                    if (state != null) {
                        target.setBlockState(cellIndex >>> 8, (cellIndex >>> 4) & 15, cellIndex & 15, state, false);
                    }
                    bits &= bits - 1;
                }
            }
        }
    }

    @Overwrite(remap = false)
    private void clear() {
        BlockState[][] states = lc2h$overlayStates;
        if (states != null) {
            long[][] cached = lc2h$cachedCells;
            int[] counts = lc2h$cachedCounts;
            for (int sectionIndex = 0; sectionIndex < states.length; sectionIndex++) {
                BlockState[] sectionStates = states[sectionIndex];
                long[] sectionCached = cached == null ? null : cached[sectionIndex];
                int cachedCount = counts == null ? 0 : counts[sectionIndex];
                if (sectionCached != null && cachedCount > 0) {
                    if (cachedCount > 2048) {
                        Arrays.fill(sectionStates, null);
                        Arrays.fill(sectionCached, 0L);
                    } else {
                        for (int wordIndex = 0; wordIndex < sectionCached.length; wordIndex++) {
                            long bits = sectionCached[wordIndex];
                            while (bits != 0L) {
                                int bit = Long.numberOfTrailingZeros(bits);
                                sectionStates[(wordIndex << 6) + bit] = null;
                                bits &= bits - 1;
                            }
                            sectionCached[wordIndex] = 0L;
                        }
                    }
                }
                if (counts != null) {
                    counts[sectionIndex] = 0;
                }
                if (sectionStates != null) {
                    lc2h$release(sectionStates);
                    states[sectionIndex] = null;
                }
            }
        }
        for (int localX = 0; localX < 16; localX++) {
            Arrays.fill(heightmap[localX], Integer.MIN_VALUE);
        }
    }

    @Unique
    private void lc2h$initializeOverlayStates() {
        lc2h$overlayStates = new BlockState[(maxY - minY) >> 4][];
    }

    @Unique
    private static final int LC2H$POOL_LIMIT = 32;

    @Unique
    private static final ThreadLocal<java.util.ArrayDeque<BlockState[]>> LC2H$POOL =
        ThreadLocal.withInitial(java.util.ArrayDeque::new);

    @Unique
    private BlockState[] lc2h$section(int sectionIndex) {
        BlockState[] section = lc2h$overlayStates[sectionIndex];
        if (section == null) {
            section = LC2H$POOL.get().pollFirst();
            if (section == null) {
                section = new BlockState[4096];
            }
            lc2h$overlayStates[sectionIndex] = section;
        }
        return section;
    }

    @Unique
    private BlockState lc2h$peek(int y, int localX, int localZ) {
        BlockState[] section = lc2h$overlayStates[(y - minY) >> 4];
        return section == null ? null : section[(localX << 8) | ((y & 15) << 4) | localZ];
    }

    @Unique
    private static void lc2h$release(BlockState[] section) {
        java.util.ArrayDeque<BlockState[]> pool = LC2H$POOL.get();
        if (pool.size() < LC2H$POOL_LIMIT) {
            pool.addFirst(section);
        }
    }
}
