package org.admany.lc2h.worldgen.lostcities;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

public final class DeferredTreeCaptureContext {
    private static final ThreadLocal<CaptureSession> ACTIVE = new org.admany.lc2h.util.FastThreadLocal<>();

    private static final AtomicInteger ACTIVE_SESSIONS = new AtomicInteger();

    private DeferredTreeCaptureContext() {
    }

    public record CapturedTree(
        BlockPos origin,
        ResourceKey<Level> dim,
        long seed,
        CaptureSource source,
        List<DeferredTreeQueue.CapturedBlock> blocks
    ) {
    }

    public enum CaptureSource {
        VANILLA_TREE,
        BOP_TREE,
        TREEPLACER,
        MIDGARD_TREEPLACER,
        MIDGARD_STRUCTURE
    }

    private static final class CaptureSession {
        private final BlockPos origin;
        private final ResourceKey<Level> dim;
        private final long seed;
        private final CaptureSource source;
        private final int baseY;
        private final it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap index = newIndex();
        private long[] keys = new long[128];
        private net.minecraft.world.level.block.state.BlockState[] states = new net.minecraft.world.level.block.state.BlockState[128];
        private int count;

        private static it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap newIndex() {
            it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap map = new it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap(256);
            map.defaultReturnValue(-1);
            return map;
        }

        private CaptureSession(BlockPos origin, ResourceKey<Level> dim, long seed, CaptureSource source) {
            this.origin = origin;
            this.dim = dim;
            this.seed = seed;
            this.source = source == null ? CaptureSource.VANILLA_TREE : source;
            this.baseY = origin.getY();
        }
    }

    public static void begin(BlockPos origin, ResourceKey<Level> dim) {
        begin(origin, dim, 0L, CaptureSource.VANILLA_TREE);
    }

    public static void begin(BlockPos origin, ResourceKey<Level> dim, long seed) {
        begin(origin, dim, seed, CaptureSource.VANILLA_TREE);
    }

    public static void begin(BlockPos origin, ResourceKey<Level> dim, long seed, CaptureSource source) {
        if (origin == null || dim == null) {
            return;
        }
        boolean replacing = ACTIVE.get() != null;
        ACTIVE.set(new CaptureSession(origin.immutable(), dim, seed, source));
        if (!replacing) {
            ACTIVE_SESSIONS.incrementAndGet();
        }
    }

    public static boolean isCapturing() {
        return ACTIVE_SESSIONS.get() != 0 && ACTIVE.get() != null;
    }

    public static void capture(BlockPos pos, BlockState state) {
        CaptureSession session = ACTIVE.get();
        if (session == null || pos == null || state == null) {
            return;
        }
        long key = pos.asLong();
        int existing = session.index.get(key);
        if (existing >= 0) {
            session.states[existing] = state;
            return;
        }
        if (session.count == session.keys.length) {
            int grown = session.count << 1;
            session.keys = java.util.Arrays.copyOf(session.keys, grown);
            session.states = java.util.Arrays.copyOf(session.states, grown);
        }
        session.keys[session.count] = key;
        session.states[session.count] = state;
        session.index.put(key, session.count++);
    }

    public static BlockState getVirtualState(BlockPos pos, BlockState actual) {
        CaptureSession session = ACTIVE.get();
        if (session == null || pos == null) {
            return actual;
        }

        int slot = session.index.get(pos.asLong());
        return slot < 0 ? actual : session.states[slot];
    }

    public static CapturedTree finish() {
        CaptureSession session = ACTIVE.get();
        if (session == null) {
            return null;
        }
        ACTIVE.remove();
        ACTIVE_SESSIONS.decrementAndGet();
        return new CapturedTree(session.origin, session.dim, session.seed, session.source, CompactBlocks.of(session.keys, session.states, session.count));
    }

    public static void clear() {
        if (ACTIVE.get() != null) {
            ACTIVE.remove();
            ACTIVE_SESSIONS.decrementAndGet();
        }
    }

    public static boolean discardStalePlacedFeatureCapture() {
        if (ACTIVE.get() == null) {
            return false;
        }
        ACTIVE.remove();
        ACTIVE_SESSIONS.decrementAndGet();
        return true;
    }
}
