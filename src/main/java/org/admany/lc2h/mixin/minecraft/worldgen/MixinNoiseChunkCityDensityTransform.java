package org.admany.lc2h.mixin.minecraft.worldgen;

import net.minecraft.server.level.ColumnPos;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.levelgen.NoiseChunk;
import net.minecraft.world.level.levelgen.NoiseRouter;
import net.minecraft.world.level.levelgen.blending.Blender;
import org.admany.lc2h.worldgen.terrain.CityDensityTransform;
import org.admany.lc2h.worldgen.terrain.CityDensityTransformBinding;
import org.admany.lc2h.worldgen.terrain.MountainCityBlendDiagnostics;
import org.admany.lc2h.worldgen.terrain.ShiftedDensityFunction;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

@Mixin(NoiseChunk.class)
public abstract class MixinNoiseChunkCityDensityTransform implements CityDensityTransformBinding,
    org.admany.lc2h.worldgen.terrain.DensityYShift {
    @Unique
    private static final boolean LC2H_DENSITY_OFFSET_MODE = Boolean.parseBoolean(
        System.getProperty("lc2h.terrain.shift.densityOffset", "false"));

    @Shadow
    @Final
    @Mutable
    private Blender blender;

    @Shadow
    @Final
    private int firstCellX;

    @Shadow
    @Final
    private int firstCellZ;

    @Shadow
    @Final
    private int cellWidth;

    @Unique
    private int lc2h$densitySamplingDepth;

    @Unique
    private boolean lc2h$noiseTransformRecorded;

    @Override
    public void lc2h$bindDensityTransform(Blender blender) {
        if (blender == null) {
            return;
        }
        this.blender = blender;
        this.lc2h$noiseTransformRecorded = false;
    }

    @Inject(method = "fillSlice", at = @At("HEAD"))
    private void lc2h$beginSliceDensitySampling(boolean firstSlice, int startCellX, CallbackInfo ci) {
        this.lc2h$densitySamplingDepth++;
    }

    @Inject(method = "fillSlice", at = @At("RETURN"))
    private void lc2h$endSliceDensitySampling(boolean firstSlice, int startCellX, CallbackInfo ci) {
        this.lc2h$densitySamplingDepth = Math.max(0, this.lc2h$densitySamplingDepth - 1);
    }

    @Inject(method = "selectCellYZ", at = @At("HEAD"))
    private void lc2h$beginCellDensitySampling(int cellY, int cellZ, CallbackInfo ci) {
        this.lc2h$densitySamplingDepth++;
    }

    @Inject(method = "selectCellYZ", at = @At("RETURN"))
    private void lc2h$endCellDensitySampling(int cellY, int cellZ, CallbackInfo ci) {
        this.lc2h$densitySamplingDepth = Math.max(0, this.lc2h$densitySamplingDepth - 1);
    }

    @Shadow
    int inCellY;

    @Redirect(method = "blockY",
        at = @At(value = "FIELD", target = "Lnet/minecraft/world/level/levelgen/NoiseChunk;inCellY:I",
            opcode = Opcodes.GETFIELD))
    private int lc2h$shiftNativeDensityY(NoiseChunk self) {
        int base = this.inCellY;
        if (LC2H_DENSITY_OFFSET_MODE || this.lc2h$densitySamplingDepth <= 0) {
            return base;
        }
        double shift = lc2h$shiftAt(self.blockX(), self.blockZ());
        if (shift <= 0.0D) {
            return base;
        }
        if (!this.lc2h$noiseTransformRecorded
            && this.blender instanceof CityDensityTransform transform) {
            this.lc2h$noiseTransformRecorded = true;
            MountainCityBlendDiagnostics.noiseTransform(
                transform.lc2h$dimension(),
                Math.floorDiv(this.firstCellX * this.cellWidth, 16),
                Math.floorDiv(this.firstCellZ * this.cellWidth, 16),
                shift);
        }
        return base + (int) Math.round(shift);
    }
    @Inject(method = "computePreliminarySurfaceLevel", at = @At("RETURN"), cancellable = true)
    private void lc2h$shiftPreliminarySurfaceLevel(long packedColumn, CallbackInfoReturnable<Integer> cir) {
        if (LC2H_DENSITY_OFFSET_MODE) {
            return;
        }
        int vanilla = cir.getReturnValueI();
        if (vanilla == Integer.MAX_VALUE) {
            return;
        }
        double shift = lc2h$shiftAt(ColumnPos.getX(packedColumn), ColumnPos.getZ(packedColumn));
        if (shift <= 0.0D) {
            return;
        }
        cir.setReturnValue(vanilla - (int) Math.round(shift));
    }

    @Inject(method = "cachedClimateSampler", at = @At("RETURN"), cancellable = true)
    private void lc2h$shiftClimateSampler(NoiseRouter router,
                                          List<Climate.ParameterPoint> points,
                                          CallbackInfoReturnable<Climate.Sampler> cir) {
        if (LC2H_DENSITY_OFFSET_MODE
            || !(this.blender instanceof CityDensityTransform transform)
            || !transform.lc2h$isDensityTransformActive()) {
            return;
        }
        Climate.Sampler vanilla = cir.getReturnValue();
        if (vanilla == null) {
            return;
        }
        ShiftedDensityFunction.ColumnShift shift = transform::lc2h$verticalDensityShift;
        cir.setReturnValue(new Climate.Sampler(
            new ShiftedDensityFunction(vanilla.temperature(), shift),
            new ShiftedDensityFunction(vanilla.humidity(), shift),
            new ShiftedDensityFunction(vanilla.continentalness(), shift),
            new ShiftedDensityFunction(vanilla.erosion(), shift),
            new ShiftedDensityFunction(vanilla.depth(), shift),
            new ShiftedDensityFunction(vanilla.weirdness(), shift),
            vanilla.spawnTarget()));
    }

    @Override
    public boolean lc2h$densityYShiftModelable() {
        Blender current = this.blender;
        if (current == Blender.empty()) {
            return true;
        }
        return !LC2H_DENSITY_OFFSET_MODE && current instanceof CityDensityTransform transform
            && transform.lc2h$isNativeShiftModelable();
    }

    @Override
    public int lc2h$densityYShift(int blockX, int blockZ) {
        if (LC2H_DENSITY_OFFSET_MODE) {
            return 0;
        }
        double shift = lc2h$shiftAt(blockX, blockZ);
        return shift <= 0.0D ? 0 : (int) Math.round(shift);
    }

    @Unique
    private Blender lc2h$shiftMemoBlender;
    @Unique
    private int lc2h$shiftMemoX = Integer.MIN_VALUE;
    @Unique
    private int lc2h$shiftMemoZ = Integer.MIN_VALUE;
    @Unique
    private double lc2h$shiftMemo;

    @Unique
    private double[] lc2h$shiftGrid;
    @Unique
    private Blender lc2h$shiftGridBlender;

    @Unique
    private double lc2h$shiftAt(int blockX, int blockZ) {
        Blender current = this.blender;
        int dx = blockX - this.firstCellX * this.cellWidth;
        int dz = blockZ - this.firstCellZ * this.cellWidth;
        if (dx >= 0 && dx <= 16 && dz >= 0 && dz <= 16) {
            double[] grid = this.lc2h$shiftGrid;
            if (grid == null || this.lc2h$shiftGridBlender != current) {
                grid = new double[17 * 17];
                java.util.Arrays.fill(grid, Double.NaN);
                this.lc2h$shiftGrid = grid;
                this.lc2h$shiftGridBlender = current;
            }
            int index = dx * 17 + dz;
            double cached = grid[index];
            if (cached == cached) {
                return cached;
            }
            double shift = lc2h$computeShift(current, blockX, blockZ);
            grid[index] = shift;
            return shift;
        }
        if (current == this.lc2h$shiftMemoBlender && blockX == this.lc2h$shiftMemoX && blockZ == this.lc2h$shiftMemoZ) {
            return this.lc2h$shiftMemo;
        }
        double shift = lc2h$computeShift(current, blockX, blockZ);
        this.lc2h$shiftMemoBlender = current;
        this.lc2h$shiftMemoX = blockX;
        this.lc2h$shiftMemoZ = blockZ;
        this.lc2h$shiftMemo = shift;
        return shift;
    }

    @Unique
    private double lc2h$computeShift(Blender current, int blockX, int blockZ) {
        double shift;
        if (!(current instanceof CityDensityTransform transform)
            || !transform.lc2h$isDensityTransformActive()) {
            shift = 0.0D;
        } else {
            shift = transform.lc2h$verticalDensityShift(blockX, blockZ);
        }
        return shift;
    }
}
