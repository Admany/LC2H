package org.admany.lc2h.worldgen.surface;

import java.lang.reflect.Method;
import java.lang.reflect.RecordComponent;
import java.util.List;
import java.util.concurrent.atomic.LongAdder;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.VerticalAnchor;
import net.minecraft.world.level.levelgen.WorldGenerationContext;
import org.admany.lc2h.LC2H;

public final class SurfaceDeepSkip {
    private static final int NEVER = 0;
    private static final int MAYBE = 1;
    private static final int ALWAYS = 2;

    public static final boolean FAST = !Boolean.getBoolean("lc2h.surface.fast.off");
    private static final boolean TABLE = !Boolean.getBoolean("lc2h.surface.deepskip.off");
    public static final boolean VERIFY = Boolean.getBoolean("lc2h.surface.fast.verify");
    public static final boolean CHECK_WRITES = Boolean.getBoolean("lc2h.surface.fast.checkwrites");
    private static final java.util.concurrent.atomic.AtomicLong WRITE_BAD = new java.util.concurrent.atomic.AtomicLong();
    private static final LongAdder VERIFY_COLUMNS = new LongAdder();
    private static final java.util.concurrent.atomic.AtomicLong VERIFY_BAD = new java.util.concurrent.atomic.AtomicLong();
    private static final boolean STATS = Boolean.getBoolean("lc2h.surface.deepskip.stats");

    private static final ThreadLocal<State> STATE = ThreadLocal.withInitial(State::new);
    private static final ClassValue<Method[]> ACCESSORS = new ClassValue<>() {
        @Override
        protected Method[] computeValue(Class<?> type) {
            RecordComponent[] components = type.getRecordComponents();
            if (components == null) {
                return null;
            }
            Method[] methods = new Method[components.length];
            for (int i = 0; i < components.length; i++) {
                Method accessor = components[i].getAccessor();
                accessor.setAccessible(true);
                methods[i] = accessor;
            }
            return methods;
        }
    };

    private static final LongAdder CHUNKS = new LongAdder();
    private static final LongAdder SKIPPED = new LongAdder();
    private static final LongAdder CONSTANT = new LongAdder();
    private static final LongAdder EVALUATED = new LongAdder();
    private static final LongAdder NOT_DEFAULT = new LongAdder();
    private static volatile boolean failureLogged;

    private SurfaceDeepSkip() {
    }

    public static final class Table {
        final boolean[] never;
        final BlockState[] constant;

        Table(boolean[] never, BlockState[] constant) {
            this.never = never;
            this.constant = constant;
        }
    }

    public static final class State {
        private Object lastRule;
        private int lastMinY;
        private int lastDepth;
        private Table lastTable;
        public Table table;
        public int minY;
        public boolean fast;
        public Lc2hSurfaceContext context;
        public Object rule;
        public BlockState defaultBlock;
        public final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        public byte[] kinds = new byte[512];
        long skipped;
        long constant;
        long evaluated;
        long notDefault;
        public boolean verify = VERIFY;
        public int lx;
        public int lz;
        public int directLimit;
        public BlockState[] original = new BlockState[512];
        public BlockState[] expected = new BlockState[512];
        private boolean pending;
        private int pendMin;
        private int pendTop;
        private int pendWx;
        private int pendWz;

        void prepare(int count) {
            if (original.length < count + 1) {
                original = new BlockState[count + 64];
                expected = new BlockState[count + 64];
            }
            java.util.Arrays.fill(expected, null);
        }

        void pend(int minBuild, int top, int wx, int wz) {
            pending = true;
            pendMin = minBuild;
            pendTop = top;
            pendWx = wx;
            pendWz = wz;
        }

        void verifyPending(ChunkAccess chunk) {
            if (!pending) {
                return;
            }
            pending = false;
            VERIFY_COLUMNS.increment();
            BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
            for (int y = pendTop; y >= pendMin; y--) {
                BlockState want = expected[y - pendMin] != null ? expected[y - pendMin] : original[y - pendMin];
                BlockState have = chunk.getBlockState(at.set(pendWx, y, pendWz));
                if (want != have && !(want.isAir() && have.isAir())) {
                    long n = VERIFY_BAD.incrementAndGet();
                    if (n <= 40) {
                        LC2H.LOGGER.warn("[LC2H] SURFACE_VERIFY mismatch at ({},{},{}) fast={} vanilla={} original={}", pendWx, y, pendWz, want, have, original[y - pendMin]);
                    }
                }
            }
        }
    }

    public static State state() {
        return STATE.get();
    }

    public static void begin(Object rule, WorldGenerationContext context) {
        State state = STATE.get();
        state.fast = false;
        state.context = null;
        state.rule = null;
        state.table = null;
        if (!FAST || !TABLE || rule == null || context == null) {
            return;
        }
        int minY = context.getMinGenY();
        int depth = context.getGenDepth();
        state.minY = minY;
        if (state.lastRule == rule && state.lastMinY == minY && state.lastDepth == depth) {
            state.table = state.lastTable;
            return;
        }
        Table table;
        try {
            table = analyze(rule, context, minY, depth);
        } catch (Throwable failure) {
            table = null;
            if (!failureLogged) {
                failureLogged = true;
                LC2H.LOGGER.warn("[LC2H] surface rule analysis disabled for this rule set: {}", failure.toString());
            }
        }
        state.lastRule = rule;
        state.lastMinY = minY;
        state.lastDepth = depth;
        state.lastTable = table;
        state.table = table;
    }

    public static void capture(State state, Object context, Object rule, BlockState defaultBlock) {
        if (!FAST || !(context instanceof Lc2hSurfaceContext surfaceContext)) {
            return;
        }
        state.context = surfaceContext;
        state.rule = rule;
        state.defaultBlock = defaultBlock;
        state.fast = true;
    }

    public static void end() {
        State state = STATE.get();
        if (state.verify && state.context != null) {
            state.verifyPending(state.context.lc2h$chunk());
            if (VERIFY_COLUMNS.sum() % 4000 < 300) {
                LC2H.LOGGER.warn("[LC2H] SURFACE_VERIFY columns={} mismatches={}", VERIFY_COLUMNS.sum(), VERIFY_BAD.get());
            }
        }
        if (STATS && state.fast) {
            CHUNKS.increment();
            SKIPPED.add(state.skipped);
            CONSTANT.add(state.constant);
            EVALUATED.add(state.evaluated);
            NOT_DEFAULT.add(state.notDefault);
            state.skipped = 0;
            state.constant = 0;
            state.evaluated = 0;
            state.notDefault = 0;
            if (CHECK_WRITES && CHUNKS.sum() % 200 == 0) {
                LC2H.LOGGER.warn("[LC2H] SURFACE_WRITE_CHECK chunks={} writeMismatches={}", CHUNKS.sum(), WRITE_BAD.get());
            }
            if (CHUNKS.sum() % 200 == 0) {
                LC2H.LOGGER.warn("[LC2H] SURFACE_FAST chunks={} skipped={} constant={} evaluated={} notDefault={} table={}", CHUNKS.sum(),
                    SKIPPED.sum(), CONSTANT.sum(), EVALUATED.sum(), NOT_DEFAULT.sum(), state.table != null);
            }
        }
        state.fast = false;
        state.context = null;
        state.rule = null;
        state.defaultBlock = null;
        state.table = null;
    }

    private static Table analyze(Object rule, WorldGenerationContext context, int minY, int depth) throws Exception {
        boolean[] never = new boolean[depth];
        BlockState[] constant = new BlockState[depth];
        boolean any = false;
        for (int i = 0; i < depth; i++) {
            Result result = rule(rule, context, minY + i);
            if (result.status == NEVER) {
                never[i] = true;
                any = true;
            } else if (result.status == ALWAYS && result.constant != null) {
                constant[i] = result.constant;
                any = true;
            }
        }
        return any ? new Table(never, constant) : null;
    }

    private record Result(int status, BlockState constant) {
        static final Result NEVER_RESULT = new Result(NEVER, null);
        static final Result MAYBE_RESULT = new Result(MAYBE, null);
    }

    private static Result rule(Object rule, WorldGenerationContext context, int y) throws Exception {
        String name = rule.getClass().getName();
        if (name.endsWith("$BlockRuleSource")) {
            Method[] parts = ACCESSORS.get(rule.getClass());
            if (parts != null && parts.length >= 1 && parts[0].invoke(rule) instanceof BlockState state) {
                return new Result(ALWAYS, state);
            }
            return new Result(ALWAYS, null);
        }
        if (name.endsWith("$TestRuleSource")) {
            Method[] parts = ACCESSORS.get(rule.getClass());
            if (parts == null || parts.length < 2) {
                return Result.MAYBE_RESULT;
            }
            int condition = condition(parts[0].invoke(rule), context, y);
            if (condition == NEVER) {
                return Result.NEVER_RESULT;
            }
            Result inner = rule(parts[1].invoke(rule), context, y);
            if (condition == ALWAYS) {
                return inner;
            }
            return inner.status == NEVER ? Result.NEVER_RESULT : Result.MAYBE_RESULT;
        }
        if (name.endsWith("$SequenceRuleSource")) {
            Method[] parts = ACCESSORS.get(rule.getClass());
            if (parts == null || parts.length < 1) {
                return Result.MAYBE_RESULT;
            }
            if (!(parts[0].invoke(rule) instanceof List<?> children)) {
                return Result.MAYBE_RESULT;
            }
            boolean uncertain = false;
            for (Object child : children) {
                Result value = rule(child, context, y);
                if (value.status == ALWAYS) {
                    return uncertain ? new Result(ALWAYS, null) : value;
                }
                if (value.status == MAYBE) {
                    uncertain = true;
                }
            }
            return uncertain ? Result.MAYBE_RESULT : Result.NEVER_RESULT;
        }
        return Result.MAYBE_RESULT;
    }

    private static int condition(Object condition, WorldGenerationContext context, int y) throws Exception {
        String name = condition.getClass().getName();
        if (name.endsWith("$AbovePreliminarySurface")) {
            return NEVER;
        }
        if (name.endsWith("$NotConditionSource")) {
            Method[] parts = ACCESSORS.get(condition.getClass());
            if (parts == null || parts.length < 1) {
                return MAYBE;
            }
            int inner = condition(parts[0].invoke(condition), context, y);
            if (inner == NEVER) {
                return ALWAYS;
            }
            if (inner == ALWAYS) {
                return NEVER;
            }
            return MAYBE;
        }
        if (name.endsWith("$VerticalGradientConditionSource")) {
            Method[] parts = ACCESSORS.get(condition.getClass());
            if (parts == null || parts.length < 3) {
                return MAYBE;
            }
            if (!(parts[1].invoke(condition) instanceof VerticalAnchor trueAt)
                || !(parts[2].invoke(condition) instanceof VerticalAnchor falseAt)) {
                return MAYBE;
            }
            if (y <= trueAt.resolveY(context)) {
                return ALWAYS;
            }
            if (y >= falseAt.resolveY(context)) {
                return NEVER;
            }
            return MAYBE;
        }
        return MAYBE;
    }

    public static void writeMismatch(int x, int y, int z, BlockState wanted) {
        long n = WRITE_BAD.incrementAndGet();
        if (n <= 20 || n % 100000 == 0) {
            LC2H.LOGGER.warn("[LC2H] SURFACE_WRITE_MISMATCH #{} at ({},{},{}) wanted={}", n, x, y, z, wanted);
        }
    }

    public static void column(State state, int wx, int wz) {
        ChunkAccess chunk = state.context.lc2h$chunk();
        SurfaceColumnPass.run(state, chunk, state.defaultBlock, wx, wz, wx - chunk.getPos().getMinBlockX(), wz - chunk.getPos().getMinBlockZ());
    }
}
