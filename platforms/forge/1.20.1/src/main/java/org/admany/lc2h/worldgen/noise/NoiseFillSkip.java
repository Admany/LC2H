package org.admany.lc2h.worldgen.noise;

import net.minecraft.world.level.levelgen.Aquifer;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.DensityFunctions;
import net.minecraft.world.level.levelgen.NoiseRouter;
import org.admany.lc2h.worldgen.terrain.DensityYShift;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.IdentityHashMap;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.LongAdder;

public final class NoiseFillSkip {
    private NoiseFillSkip() {
    }

    private static final Logger LOGGER = LogManager.getLogger("LC2H-NoiseSkip");

    public static final boolean ENABLED = !"false".equalsIgnoreCase(System.getProperty("lc2h.noiseSkip", "true"));
    public static final boolean VERIFY = Boolean.getBoolean("lc2h.noiseSkip.verify");
    static final double MARGIN = 1.0E-4D;

    private static final LongAdder CHUNKS = new LongAdder();
    private static final LongAdder UNSUPPORTED = new LongAdder();
    private static final LongAdder CELLS = new LongAdder();
    private static final LongAdder SKIPPED_CELLS = new LongAdder();
    private static final LongAdder CORNER_COLUMNS = new LongAdder();
    private static final LongAdder CORNERS = new LongAdder();
    private static final LongAdder SKIPPED_CORNERS = new LongAdder();
    private static final LongAdder PLAN_NANOS = new LongAdder();
    private static final LongAdder VERIFY_BLOCKS = new LongAdder();
    private static final AtomicLong VERIFY_BAD = new AtomicLong();
    private static final LongAdder VERIFY_CORNERS = new LongAdder();
    private static final AtomicLong VERIFY_CORNER_BAD = new AtomicLong();
    private static final ConcurrentHashMap<String, LongAdder> REASONS = new ConcurrentHashMap<>();

    public static String diagnostics() {
        long cells = CELLS.sum();
        long corners = CORNERS.sum();
        long chunks = CHUNKS.sum();
        return "enabled=" + ENABLED + ", verify=" + VERIFY + ", chunks=" + chunks
            + ", unsupported=" + UNSUPPORTED.sum() + " " + REASONS
            + ", cells=" + cells + ", skippedCells=" + SKIPPED_CELLS.sum()
            + String.format(java.util.Locale.ROOT, " (%.1f%%)", cells == 0 ? 0.0 : 100.0 * SKIPPED_CELLS.sum() / cells)
            + ", corners=" + corners + ", skippedCorners=" + SKIPPED_CORNERS.sum()
            + String.format(java.util.Locale.ROOT, " (%.1f%%)", corners == 0 ? 0.0 : 100.0 * SKIPPED_CORNERS.sum() / corners)
            + ", planUsPerChunk="
            + String.format(java.util.Locale.ROOT, "%.1f", chunks == 0 ? 0.0 : PLAN_NANOS.sum() / 1000.0 / chunks)
            + ", verifyBlocks=" + VERIFY_BLOCKS.sum() + ", verifyBad=" + VERIFY_BAD.get()
            + ", verifyCorners=" + VERIFY_CORNERS.sum() + ", verifyCornerBad=" + VERIFY_CORNER_BAD.get();
    }

    static void unsupported(String reason) {
        UNSUPPORTED.increment();
        REASONS.computeIfAbsent(reason, ignored -> new LongAdder()).increment();
    }

    public static void verifyBlock(boolean bad, int x, int y, int z) {
        VERIFY_BLOCKS.increment();
        if (bad && VERIFY_BAD.incrementAndGet() <= 10) {
            LOGGER.warn("[LC2H] noise skip MISMATCH: planned air cell has a non-air block at {},{},{}", x, y, z);
        }
    }

    public static Plan build(Object chunk, List<?> interpolators, NoiseRouter router, Aquifer aquifer,
                             Object beardifier, int countXZ, int countY, int minCellY, int cellWidth,
                             int cellHeight, int firstCellX, int firstCellZ) {
        if (!ENABLED) {
            return null;
        }
        long started = System.nanoTime();
        try {
            if (!(aquifer instanceof AquiferAirProof proof) || !proof.lc2h$airProofEnabled()) {
                unsupported("aquifer");
                return null;
            }
            if (!(chunk instanceof DensityYShift shift) || !shift.lc2h$densityYShiftModelable()) {
                unsupported("blend");
                return null;
            }
            BeardCellProbe beard = null;
            if (beardifier instanceof BeardCellProbe probe) {
                beard = probe;
            } else if (beardifier == null || !beardifier.getClass().getName().endsWith("$BeardifierMarker")) {
                unsupported("beardifier");
                return null;
            }
            IdentityHashMap<Object, Integer> index = new IdentityHashMap<>();
            for (int i = 0; i < interpolators.size(); i++) {
                index.put(interpolators.get(i), i);
            }
            DensityBounds.Compiler compiler = new DensityBounds.Compiler(index, true);
            DensityBounds.Node root = compiler.compile(router.finalDensity());
            DensityBounds.Node[] fillers = new DensityBounds.Node[interpolators.size()];
            for (int i = 0; i < fillers.length; i++) {
                fillers[i] = compiler.compileInterpolatorFiller(interpolators.get(i));
            }
            Plan plan = new Plan(index, interpolators.toArray(), fillers, proof, shift, beard, countXZ, countY,
                minCellY, cellWidth, cellHeight, firstCellX, firstCellZ);
            plan.decide(root);
            CHUNKS.increment();
            return plan;
        } catch (DensityBounds.UnsupportedTree e) {
            unsupported(e.getMessage());
            return null;
        } catch (RuntimeException e) {
            unsupported(e.getClass().getSimpleName());
            return null;
        } finally {
            PLAN_NANOS.add(System.nanoTime() - started);
        }
    }

    public static final class Plan implements DensityBounds.CellSource {
        private final IdentityHashMap<Object, Integer> index;
        private final Object[] interpolators;
        private final DensityBounds.Node[] fillers;
        private final AquiferAirProof aquifer;
        private final DensityYShift shift;
        private final BeardCellProbe beard;
        private final int countXZ;
        private final int countY;
        private final int minCellY;
        private final int cellWidth;
        private final int cellHeight;
        private final int firstCellX;
        private final int firstCellZ;
        private final int cornerSide;
        private final int cornerHeight;
        private final boolean[] skip;
        private final boolean[] needed;
        private final double[][] cornerLo;
        private final double[][] cornerHi;
        private final boolean[][] cornerDone;
        private final DensityBounds.Eval pointEval = new DensityBounds.Eval();
        private final DensityBounds.Eval cellEval = new DensityBounds.Eval();
        private int cellX;
        private int cellY;
        private int cellZ;
        private boolean beardFree;

        Plan(IdentityHashMap<Object, Integer> index, Object[] interpolators, DensityBounds.Node[] fillers,
             AquiferAirProof aquifer, DensityYShift shift, BeardCellProbe beard, int countXZ, int countY,
             int minCellY, int cellWidth, int cellHeight, int firstCellX, int firstCellZ) {
            this.index = index;
            this.interpolators = interpolators;
            this.fillers = fillers;
            this.aquifer = aquifer;
            this.shift = shift;
            this.beard = beard;
            this.countXZ = countXZ;
            this.countY = countY;
            this.minCellY = minCellY;
            this.cellWidth = cellWidth;
            this.cellHeight = cellHeight;
            this.firstCellX = firstCellX;
            this.firstCellZ = firstCellZ;
            this.cornerSide = countXZ + 1;
            this.cornerHeight = countY + 1;
            this.skip = new boolean[countXZ * countXZ * countY];
            this.needed = new boolean[cornerSide * cornerSide * cornerHeight];
            this.cornerLo = new double[interpolators.length][];
            this.cornerHi = new double[interpolators.length][];
            this.cornerDone = new boolean[interpolators.length][];
            this.cellEval.cellMode = true;
            this.cellEval.cell = this;
            this.pointEval.cellMode = false;
        }

        public boolean matches(int minCellY, int countY, int cellWidth, int cellHeight) {
            return this.minCellY == minCellY && this.countY == countY && this.cellWidth == cellWidth
                && this.cellHeight == cellHeight && this.countXZ * cellWidth == 16;
        }

        public boolean skip(int x, int y, int z) {
            return skip[(x * countXZ + z) * countY + y];
        }

        @Override
        public boolean beardFree() {
            return beardFree;
        }

        @Override
        public void interpolatorHull(int interpolator, DensityBounds.Eval e) {
            double lo = Double.POSITIVE_INFINITY;
            double hi = Double.NEGATIVE_INFINITY;
            for (int dx = 0; dx <= 1; dx++) {
                for (int dz = 0; dz <= 1; dz++) {
                    for (int dy = 0; dy <= 1; dy++) {
                        int corner = corner(interpolator, cellX + dx, cellY + dy, cellZ + dz);
                        lo = Math.min(lo, cornerLo[interpolator][corner]);
                        hi = Math.max(hi, cornerHi[interpolator][corner]);
                    }
                }
            }
            e.lo = lo;
            e.hi = hi;
        }

        private int corner(int interpolator, int cx, int cy, int cz) {
            int i = (cx * cornerSide + cz) * cornerHeight + cy;
            double[] lo = cornerLo[interpolator];
            if (lo == null) {
                int n = cornerSide * cornerSide * cornerHeight;
                lo = new double[n];
                cornerLo[interpolator] = lo;
                cornerHi[interpolator] = new double[n];
                cornerDone[interpolator] = new boolean[n];
            }
            if (!cornerDone[interpolator][i]) {
                int x = (firstCellX + cx) * cellWidth;
                int z = (firstCellZ + cz) * cellWidth;
                pointEval.x = x;
                pointEval.z = z;
                pointEval.y = (cy + minCellY) * cellHeight + shift.lc2h$densityYShift(x, z);
                fillers[interpolator].eval(pointEval);
                lo[i] = Double.isNaN(pointEval.lo) ? Double.NEGATIVE_INFINITY : pointEval.lo;
                cornerHi[interpolator][i] = Double.isNaN(pointEval.hi) ? Double.POSITIVE_INFINITY : pointEval.hi;
                cornerDone[interpolator][i] = true;
            }
            return i;
        }

        void decide(DensityBounds.Node root) {
            long skipped = 0;
            for (int x = 0; x < countXZ; x++) {
                for (int z = 0; z < countXZ; z++) {
                    int minX = (firstCellX + x) * cellWidth;
                    int minZ = (firstCellZ + z) * cellWidth;
                    beardFree = beard == null || beard.lc2h$cellBeardFree(minX, minZ);
                    if (!beardFree) {
                        continue;
                    }
                    int shiftMin = Integer.MAX_VALUE;
                    int shiftMax = Integer.MIN_VALUE;
                    for (int dx = 0; dx < cellWidth; dx++) {
                        for (int dz = 0; dz < cellWidth; dz++) {
                            int s = shift.lc2h$densityYShift(minX + dx, minZ + dz);
                            shiftMin = Math.min(shiftMin, s);
                            shiftMax = Math.max(shiftMax, s);
                        }
                    }
                    cellX = x;
                    cellZ = z;
                    for (int y = countY - 1; y >= 0; y--) {
                        cellY = y;
                        int baseY = (y + minCellY) * cellHeight;
                        cellEval.yLo = baseY + shiftMin;
                        cellEval.yHi = baseY + cellHeight - 1 + shiftMax;
                        root.eval(cellEval);
                        if (!(cellEval.hi < -MARGIN) || !cellAir(minX, baseY, minZ)) {
                            break;
                        }
                        skip[(x * countXZ + z) * countY + y] = true;
                        skipped++;
                    }
                }
            }
            long skippedCorners = 0;
            for (int cx = 0; cx < cornerSide; cx++) {
                for (int cz = 0; cz < cornerSide; cz++) {
                    for (int cy = 0; cy < cornerHeight; cy++) {
                        boolean need = false;
                        for (int x = Math.max(0, cx - 1); x <= Math.min(countXZ - 1, cx) && !need; x++) {
                            for (int z = Math.max(0, cz - 1); z <= Math.min(countXZ - 1, cz) && !need; z++) {
                                for (int y = Math.max(0, cy - 1); y <= Math.min(countY - 1, cy); y++) {
                                    if (!skip[(x * countXZ + z) * countY + y]) {
                                        need = true;
                                        break;
                                    }
                                }
                            }
                        }
                        needed[(cx * cornerSide + cz) * cornerHeight + cy] = need;
                        if (!need) {
                            skippedCorners++;
                        }
                    }
                }
            }
            CELLS.add((long) countXZ * countXZ * countY);
            SKIPPED_CELLS.add(skipped);
            CORNERS.add((long) cornerSide * cornerSide * cornerHeight);
            SKIPPED_CORNERS.add(skippedCorners);
        }

        private boolean cellAir(int minX, int baseY, int minZ) {
            for (int dy = cellHeight - 1; dy >= 0; dy--) {
                int y = baseY + dy;
                for (int dx = 0; dx < cellWidth; dx++) {
                    for (int dz = 0; dz < cellWidth; dz++) {
                        if (!aquifer.lc2h$provesAir(minX + dx, y, minZ + dz)) {
                            return false;
                        }
                    }
                }
            }
            return true;
        }

        public void fill(Object interpolator, double[] values, DensityFunction.ContextProvider provider,
                         int cx, int cz) {
            DensityFunction function = (DensityFunction) interpolator;
            if (cx < 0 || cz < 0 || cx >= cornerSide || cz >= cornerSide || !index.containsKey(interpolator)) {
                function.fillArray(values, provider);
                return;
            }
            int base = (cx * cornerSide + cz) * cornerHeight;
            int prefix = 0;
            while (prefix < cornerHeight && needed[base + prefix]) {
                prefix++;
            }
            boolean isPrefix = true;
            for (int i = prefix; i < cornerHeight; i++) {
                if (needed[base + i]) {
                    isPrefix = false;
                    break;
                }
            }
            if (prefix == cornerHeight || !isPrefix) {
                function.fillArray(values, provider);
                return;
            }
            CORNER_COLUMNS.increment();
            if (prefix == 0 && !VERIFY) {
                return;
            }
            DensityFunction filler = ((DensityFunctions.MarkerOrMarked) interpolator).wrapped();
            double[] part = scratch(prefix);
            prefixProvider.base = provider;
            filler.fillArray(part, prefixProvider);
            System.arraycopy(part, 0, values, 0, prefix);
            if (VERIFY) {
                for (int i = 0; i < prefix; i++) {
                    double point = filler.compute(provider.forIndex(i));
                    VERIFY_CORNERS.increment();
                    if (Double.doubleToRawLongBits(part[i]) != Double.doubleToRawLongBits(point)
                        && VERIFY_CORNER_BAD.incrementAndGet() <= 10) {
                        LOGGER.warn("[LC2H] noise skip corner MISMATCH {}: point={} prefix={}", i, point, part[i]);
                    }
                }
            }
        }

        private final double[][] scratch = new double[64][];
        private final PrefixProvider prefixProvider = new PrefixProvider();

        private double[] scratch(int length) {
            double[] array = scratch[length];
            if (array == null) {
                array = new double[length];
                scratch[length] = array;
            }
            return array;
        }
    }

    static final class PrefixProvider implements DensityFunction.ContextProvider {
        DensityFunction.ContextProvider base;

        @Override
        public DensityFunction.FunctionContext forIndex(int index) {
            return base.forIndex(index);
        }

        @Override
        public void fillAllDirectly(double[] values, DensityFunction function) {
            for (int i = 0; i < values.length; i++) {
                values[i] = function.compute(base.forIndex(i));
            }
        }
    }
}
