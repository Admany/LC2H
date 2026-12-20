package org.admany.lc2h.mixin.minecraft.worldgen;

import net.minecraft.world.level.levelgen.synth.NormalNoise;
import net.minecraft.world.level.levelgen.synth.PerlinNoise;
import org.admany.lc2h.worldgen.noise.NativeNoise;
import org.admany.lc2h.worldgen.noise.NativeNoiseHandles;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

@Mixin(NormalNoise.class)
public abstract class MixinNormalNoiseNative {
    @Shadow @Final private double valueFactor;
    @Shadow @Final private PerlinNoise first;
    @Shadow @Final private PerlinNoise second;

    @Unique
    private volatile long lc2h$handle;
    @Unique
    private volatile boolean lc2h$resolved;

    @Overwrite
    public double getValue(double x, double y, double z) {
        long handle = this.lc2h$handle;
        if (handle == 0L) {
            if (this.lc2h$resolved) {
                return this.lc2h$vanilla(x, y, z);
            }
            handle = this.lc2h$resolve();
            if (handle == 0L) {
                return this.lc2h$vanilla(x, y, z);
            }
        }
        double value = NativeNoise.normalValue(handle, x, y, z);
        if (NativeNoiseHandles.VERIFY_LIMIT > 0L && NativeNoiseHandles.verifying()) {
            NativeNoiseHandles.record(value, this.lc2h$vanilla(x, y, z));
        }
        return value;
    }

    @Unique
    private synchronized long lc2h$resolve() {
        if (!this.lc2h$resolved) {
            this.lc2h$handle = NativeNoiseHandles.create((NormalNoise) (Object) this);
            this.lc2h$resolved = true;
        }
        return this.lc2h$handle;
    }

    @Unique
    private double lc2h$vanilla(double x, double y, double z) {
        double d0 = x * 1.0181268882175227D;
        double d1 = y * 1.0181268882175227D;
        double d2 = z * 1.0181268882175227D;
        return (this.first.getValue(x, y, z) + this.second.getValue(d0, d1, d2)) * this.valueFactor;
    }
}
