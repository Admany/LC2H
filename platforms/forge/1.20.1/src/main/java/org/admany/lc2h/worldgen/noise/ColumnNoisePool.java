package org.admany.lc2h.worldgen.noise;

import net.minecraft.util.Mth;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Aquifer;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseChunk;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.NoiseSettings;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.blending.Blender;
import org.admany.lc2h.mixin.accessor.minecraft.NoiseBasedChunkGeneratorInvoker;
import org.apache.commons.lang3.mutable.MutableObject;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.OptionalInt;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Predicate;

public final class ColumnNoisePool {
    private ColumnNoisePool() {
    }

    private static final Logger LOGGER = LogManager.getLogger("LC2H-ColumnNoise");

    public static final boolean ENABLED = !"false".equalsIgnoreCase(System.getProperty("lc2h.columnNoise", "true"))
        && ColumnNoiseChunk.class.isAssignableFrom(NoiseChunk.class);
    private static final boolean LAZY = !"false".equalsIgnoreCase(System.getProperty("lc2h.columnNoise.lazy", "true"));
    private static final AtomicInteger VERIFY_LEFT = new AtomicInteger(Integer.getInteger("lc2h.columnNoise.verify", 0));
    private static final AtomicLong VERIFIED = new AtomicLong();
    private static final AtomicLong MISMATCHES = new AtomicLong();
    private static final AtomicLong REUSED = new AtomicLong();
    private static final AtomicLong BUILT = new AtomicLong();

    private static final ThreadLocal<Slot> SLOT = ThreadLocal.withInitial(Slot::new);

    private static final class Slot {
        NoiseChunk chunk;
        RandomState random;
        NoiseGeneratorSettings settings;
        NoiseSettings noiseSettings;
        Aquifer.FluidPicker fluidPicker;
        boolean busy;
    }

    private static final java.util.concurrent.atomic.LongAdder RUN_NANOS = new java.util.concurrent.atomic.LongAdder();
    private static final java.util.concurrent.atomic.LongAdder RUNS = new java.util.concurrent.atomic.LongAdder();

    public static String diagnostics() {
        long runs = RUNS.sum();
        return "reused=" + REUSED.get() + ", built=" + BUILT.get() + ", verified=" + VERIFIED.get()
            + ", mismatches=" + MISMATCHES.get() + ", runs=" + runs + ", avgUs="
            + (runs == 0 ? "n/a" : String.format(java.util.Locale.ROOT, "%.1f", RUN_NANOS.sum() / 1000.0 / runs));
    }

    public static OptionalInt iterate(NoiseBasedChunkGenerator generator, NoiseGeneratorSettings settings,
                                      Aquifer.FluidPicker fluidPicker, LevelHeightAccessor level, RandomState random,
                                      int x, int z, MutableObject<NoiseColumn> column, Predicate<BlockState> stop) {
        if (!ENABLED) {
            return null;
        }
        Slot slot = SLOT.get();
        if (slot.busy) {
            return null;
        }
        slot.busy = true;
        OptionalInt result;
        long started = System.nanoTime();
        try {
            result = run(slot, settings, fluidPicker, level, random, x, z, column, stop);
        } finally {
            slot.busy = false;
            RUN_NANOS.add(System.nanoTime() - started);
            RUNS.increment();
        }
        if (VERIFY_LEFT.get() > 0 && VERIFY_LEFT.getAndDecrement() > 0) {
            verify(generator, settings, level, random, x, z, column, stop, result);
        }
        return result;
    }

    private static OptionalInt run(Slot slot, NoiseGeneratorSettings settings, Aquifer.FluidPicker fluidPicker,
                                   LevelHeightAccessor level, RandomState random, int x, int z,
                                   MutableObject<NoiseColumn> column, Predicate<BlockState> stop) {
        NoiseSettings noisesettings = settings.noiseSettings().clampToHeightAccessor(level);
        int i = noisesettings.getCellHeight();
        int j = noisesettings.minY();
        int k = Mth.floorDiv(j, i);
        int l = Mth.floorDiv(noisesettings.height(), i);
        if (l <= 0) {
            return OptionalInt.empty();
        }
        BlockState[] ablockstate;
        if (column == null) {
            ablockstate = null;
        } else {
            ablockstate = new BlockState[noisesettings.height()];
            column.setValue(new NoiseColumn(j, ablockstate));
        }

        int i1 = noisesettings.getCellWidth();
        int j1 = Math.floorDiv(x, i1);
        int k1 = Math.floorDiv(z, i1);
        int l1 = Math.floorMod(x, i1);
        int i2 = Math.floorMod(z, i1);
        int j2 = j1 * i1;
        int k2 = k1 * i1;
        double d0 = (double) l1 / (double) i1;
        double d1 = (double) i2 / (double) i1;
        NoiseChunk noisechunk = acquire(slot, settings, noisesettings, fluidPicker, random, j2, k2);
        boolean columnOnly = l1 == 0 && i2 == 0;
        ((ColumnNoiseChunk) noisechunk).lc2h$setColumnOnly(columnOnly);
        if (noisechunk.aquifer() instanceof AquiferColumnMode columnAquifer) {
            columnAquifer.lc2h$setColumnMode(true);
        }
        FillSkipChunk lazy = LAZY && columnOnly && noisechunk instanceof FillSkipChunk f ? f : null;
        if (lazy != null) {
            lazy.lc2h$setLazyColumn(true);
        }
        try {
            return walk(noisechunk, lazy, settings, ablockstate, stop, x, z, i, k, l, d0, d1);
        } finally {
            if (lazy != null) {
                lazy.lc2h$setLazyColumn(false);
            }
        }
    }

    private static OptionalInt walk(NoiseChunk noisechunk, FillSkipChunk lazy, NoiseGeneratorSettings settings,
                                    BlockState[] ablockstate, Predicate<BlockState> stop, int x, int z,
                                    int i, int k, int l, double d0, double d1) {
        noisechunk.initializeForFirstCellX();
        noisechunk.advanceCellX(0);

        for (int l2 = l - 1; l2 >= 0; --l2) {
            if (lazy != null) {
                lazy.lc2h$ensureColumnCorners(l2);
            }
            noisechunk.selectCellYZ(l2, 0);

            for (int i3 = i - 1; i3 >= 0; --i3) {
                int j3 = (k + l2) * i + i3;
                double d2 = (double) i3 / (double) i;
                noisechunk.updateForY(j3, d2);
                noisechunk.updateForX(x, d0);
                noisechunk.updateForZ(z, d1);
                BlockState blockstate = ((ColumnNoiseChunk) noisechunk).lc2h$interpolatedState();
                BlockState blockstate1 = blockstate == null ? settings.defaultBlock() : blockstate;
                if (ablockstate != null) {
                    int k3 = l2 * i + i3;
                    ablockstate[k3] = blockstate1;
                }

                if (stop != null && stop.test(blockstate1)) {
                    noisechunk.stopInterpolation();
                    return OptionalInt.of(j3 + 1);
                }
            }
        }

        noisechunk.stopInterpolation();
        return OptionalInt.empty();
    }

    private static NoiseChunk acquire(Slot slot, NoiseGeneratorSettings settings, NoiseSettings noiseSettings,
                                      Aquifer.FluidPicker fluidPicker, RandomState random, int startX, int startZ) {
        NoiseChunk chunk = slot.chunk;
        if (chunk != null && slot.random == random && slot.settings == settings && slot.fluidPicker == fluidPicker
            && noiseSettings.equals(slot.noiseSettings)
            && ((ColumnNoiseChunk) chunk).lc2h$relocateColumn(startX, startZ, random, settings, fluidPicker)) {
            REUSED.incrementAndGet();
            return chunk;
        }
        chunk = construct(random, startX, startZ, noiseSettings, settings, fluidPicker);
        BUILT.incrementAndGet();
        slot.chunk = chunk;
        slot.random = random;
        slot.settings = settings;
        slot.noiseSettings = noiseSettings;
        slot.fluidPicker = fluidPicker;
        return chunk;
    }

    private static volatile java.lang.reflect.Constructor<?> CONSTRUCTOR;
    private static volatile Object BEARDIFIER_MARKER;

    private static NoiseChunk construct(RandomState random, int startX, int startZ, NoiseSettings noiseSettings,
                                        NoiseGeneratorSettings settings, Aquifer.FluidPicker fluidPicker) {
        try {
            java.lang.reflect.Constructor<?> ctor = CONSTRUCTOR;
            Object marker = BEARDIFIER_MARKER;
            if (ctor == null || marker == null) {
                for (java.lang.reflect.Constructor<?> c : NoiseChunk.class.getConstructors()) {
                    if (c.getParameterCount() == 9) {
                        ctor = c;
                    }
                }
                Class<?> markerClass = Class.forName("net.minecraft.world.level.levelgen.DensityFunctions$BeardifierMarker",
                    false, NoiseChunk.class.getClassLoader());
                marker = markerClass.getEnumConstants()[0];
                CONSTRUCTOR = ctor;
                BEARDIFIER_MARKER = marker;
            }
            return (NoiseChunk) ctor.newInstance(1, random, startX, startZ, noiseSettings, marker, settings,
                fluidPicker, Blender.empty());
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("LC2H column noise: can not build NoiseChunk", e);
        }
    }

    private static void verify(NoiseBasedChunkGenerator generator, NoiseGeneratorSettings settings,
                               LevelHeightAccessor level, RandomState random,
                               int x, int z, MutableObject<NoiseColumn> column, Predicate<BlockState> stop,
                               OptionalInt pooled) {
        Slot slot = SLOT.get();
        MutableObject<NoiseColumn> vanillaColumn = column == null ? null : new MutableObject<>();
        OptionalInt vanilla;
        slot.busy = true;
        try {
            vanilla = ((NoiseBasedChunkGeneratorInvoker) generator)
                .lc2h$iterateNoiseColumn(level, random, x, z, vanillaColumn, stop);
        } finally {
            slot.busy = false;
        }
        boolean same = vanilla.equals(pooled);
        if (same && column != null) {
            NoiseSettings ns = settings.noiseSettings().clampToHeightAccessor(level);
            same = sameColumn(column.getValue(), vanillaColumn.getValue(), ns.minY(), ns.height());
        }
        long n = VERIFIED.incrementAndGet();
        if (!same) {
            long m = MISMATCHES.incrementAndGet();
            if (m <= 10) {
                LOGGER.warn("[LC2H] column noise MISMATCH at {},{}: pooled={} vanilla={}", x, z, pooled, vanilla);
            }
        }
        if (n % 256 == 0 || VERIFY_LEFT.get() <= 0) {
            LOGGER.info("[LC2H] column noise verify: {}", diagnostics());
        }
    }

    private static boolean sameColumn(NoiseColumn a, NoiseColumn b, int minY, int height) {
        if (a == null || b == null) {
            return a == b;
        }
        for (int y = minY; y < minY + height; y++) {
            if (a.getBlock(y) != b.getBlock(y)) {
                return false;
            }
        }
        return true;
    }
}
