package org.admany.lc2h.worldgen.noise;

import it.unimi.dsi.fastutil.doubles.DoubleList;
import net.minecraft.world.level.levelgen.synth.ImprovedNoise;
import net.minecraft.world.level.levelgen.synth.NormalNoise;
import net.minecraft.world.level.levelgen.synth.PerlinNoise;
import org.admany.lc2h.mixin.accessor.minecraft.ImprovedNoiseAccessor;
import org.admany.lc2h.mixin.accessor.minecraft.NormalNoiseAccessor;
import org.admany.lc2h.mixin.accessor.minecraft.PerlinNoiseAccessor;
import org.apache.logging.log4j.LogManager;

import java.util.concurrent.atomic.AtomicLong;

public final class NativeNoiseHandles {
    public static final boolean ENABLED = NativeNoise.AVAILABLE
        && !"false".equalsIgnoreCase(System.getProperty("lc2h.nativeNoise", "true"));
    public static final long VERIFY_LIMIT = Long.getLong("lc2h.nativeNoise.verify", 0L);
    private static final AtomicLong VERIFIED = new AtomicLong();
    private static final AtomicLong VERIFY_BAD = new AtomicLong();
    private static final AtomicLong HANDLES = new AtomicLong();
    private static final AtomicLong FAILED = new AtomicLong();

    private NativeNoiseHandles() {
    }

    public static String diagnostics() {
        return "status=" + NativeNoise.STATUS + ", enabled=" + ENABLED + ", handles=" + HANDLES.get()
            + ", failed=" + FAILED.get() + ", verified=" + VERIFIED.get() + ", verifyBad=" + VERIFY_BAD.get();
    }

    public static long create(NormalNoise noise) {
        if (!ENABLED || noise == null) {
            return 0L;
        }
        try {
            NormalNoiseAccessor normal = (NormalNoiseAccessor) (Object) noise;
            long first = perlin(normal.lc2h$first());
            long second = perlin(normal.lc2h$second());
            long created = first == 0L || second == 0L ? 0L
                : NativeNoise.createNormal(first, second, normal.lc2h$valueFactor());
            if (created != 0L) {
                HANDLES.incrementAndGet();
            } else {
                FAILED.incrementAndGet();
            }
            return created;
        } catch (Throwable t) {
            FAILED.incrementAndGet();
            LogManager.getLogger("LC2H").warn("[LC2H] native noise handle failed: {}", t.toString());
            return 0L;
        }
    }

    private static long perlin(PerlinNoise perlin) {
        PerlinNoiseAccessor access = (PerlinNoiseAccessor) perlin;
        ImprovedNoise[] levels = access.lc2h$noiseLevels();
        DoubleList amplitudes = access.lc2h$amplitudes();
        int n = levels.length;
        double[] amps = new double[n];
        byte[] present = new byte[n];
        double[] origins = new double[n * 3];
        byte[] perms = new byte[n * 256];
        for (int i = 0; i < n; i++) {
            amps[i] = amplitudes.getDouble(i);
            ImprovedNoise level = levels[i];
            if (level != null) {
                present[i] = 1;
                origins[i * 3] = level.xo;
                origins[i * 3 + 1] = level.yo;
                origins[i * 3 + 2] = level.zo;
                System.arraycopy(((ImprovedNoiseAccessor) (Object) level).lc2h$permutation(), 0, perms, i * 256, 256);
            }
        }
        return NativeNoise.createPerlin(access.lc2h$lowestFreqInputFactor(), access.lc2h$lowestFreqValueFactor(),
            amps, present, origins, perms);
    }

    public static boolean verifying() {
        return VERIFY_LIMIT > 0L && VERIFIED.get() < VERIFY_LIMIT;
    }

    public static void record(double nativeValue, double vanilla) {
        if (Double.doubleToRawLongBits(vanilla) != Double.doubleToRawLongBits(nativeValue)) {
            long bad = VERIFY_BAD.incrementAndGet();
            if (bad <= 5) {
                LogManager.getLogger("LC2H").warn("[LC2H] native noise MISMATCH native={} vanilla={}",
                    nativeValue, vanilla);
            }
        }
        long checked = VERIFIED.incrementAndGet();
        if (checked == VERIFY_LIMIT) {
            LogManager.getLogger("LC2H").warn("[LC2H] native noise verify: checked={} bad={}", checked,
                VERIFY_BAD.get());
        }
    }
}
