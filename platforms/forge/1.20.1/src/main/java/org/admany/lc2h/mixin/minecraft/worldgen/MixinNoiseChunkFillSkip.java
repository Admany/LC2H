package org.admany.lc2h.mixin.minecraft.worldgen;

import net.minecraft.world.level.levelgen.Aquifer;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.DensityFunctions;
import net.minecraft.world.level.levelgen.NoiseChunk;
import net.minecraft.world.level.levelgen.NoiseRouter;
import org.admany.lc2h.worldgen.noise.FillSkipChunk;
import org.admany.lc2h.worldgen.noise.NoiseFillSkip;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

@Mixin(NoiseChunk.class)
public abstract class MixinNoiseChunkFillSkip implements FillSkipChunk {
    @Shadow @Final List<?> interpolators;
    @Shadow @Final int cellCountXZ;
    @Shadow @Final int cellCountY;
    @Shadow @Final int cellNoiseMinY;
    @Shadow @Final private int firstCellX;
    @Shadow @Final private int firstCellZ;
    @Shadow @Final int cellWidth;
    @Shadow @Final int cellHeight;
    @Shadow @Final private Aquifer aquifer;
    @Shadow private int cellStartBlockZ;
    @Shadow private int cellStartBlockX;
    @Shadow private int inCellX;
    @Shadow private int inCellZ;
    @Shadow long arrayInterpolationCounter;
    @Shadow @Final private DensityFunction.ContextProvider sliceFillingContextProvider;
    @Shadow @Final private DensityFunctions.BeardifierOrMarker beardifier;

    @Unique private NoiseRouter lc2h$skipRouter;
    @Unique private NoiseFillSkip.Plan lc2h$fillPlan;
    @Unique private int lc2h$sliceCellX;
    @Unique private boolean lc2h$lazyColumn;
    @Unique private double[][] lc2h$lazyValues;
    @Unique private DensityFunction[] lc2h$lazyFillers;
    @Unique private int lc2h$lazyCount;
    @Unique private int lc2h$lazyNext;

    @Override
    public void lc2h$setLazyColumn(boolean lazy) {
        this.lc2h$lazyColumn = lazy;
        this.lc2h$lazyCount = 0;
        this.lc2h$lazyNext = this.cellCountY;
        if (lazy && (this.lc2h$lazyValues == null || this.lc2h$lazyValues.length != this.interpolators.size())) {
            this.lc2h$lazyValues = new double[this.interpolators.size()][];
            this.lc2h$lazyFillers = new DensityFunction[this.interpolators.size()];
        }
        if (!lazy && this.lc2h$lazyValues != null) {
            java.util.Arrays.fill(this.lc2h$lazyValues, null);
        }
    }

    @Override
    public void lc2h$ensureColumnCorners(int lowestCorner) {
        int count = this.lc2h$lazyCount;
        if (count == 0) {
            return;
        }
        double[][] values = this.lc2h$lazyValues;
        DensityFunction[] fillers = this.lc2h$lazyFillers;
        while (this.lc2h$lazyNext >= lowestCorner) {
            int corner = this.lc2h$lazyNext--;
            this.cellStartBlockX = this.firstCellX * this.cellWidth;
            this.inCellX = 0;
            this.cellStartBlockZ = this.firstCellZ * this.cellWidth;
            this.inCellZ = 0;
            this.arrayInterpolationCounter++;
            DensityFunction.FunctionContext context = this.sliceFillingContextProvider.forIndex(corner);
            for (int i = 0; i < count; i++) {
                values[i][corner] = fillers[i].compute(context);
            }
        }
    }

    @ModifyVariable(method = "<init>", at = @At("STORE"), ordinal = 1)
    private NoiseRouter lc2h$captureSkipRouter(NoiseRouter router) {
        this.lc2h$skipRouter = router;
        return router;
    }

    @Override
    public NoiseFillSkip.Plan lc2h$buildFillPlan() {
        if (this.lc2h$skipRouter == null) {
            return null;
        }
        return NoiseFillSkip.build(this, this.interpolators, this.lc2h$skipRouter, this.aquifer,
            this.beardifier, this.cellCountXZ, this.cellCountY, this.cellNoiseMinY, this.cellWidth,
            this.cellHeight, this.firstCellX, this.firstCellZ);
    }

    @Override
    public void lc2h$setFillPlan(NoiseFillSkip.Plan plan) {
        this.lc2h$fillPlan = plan;
    }

    @Override
    public int lc2h$cellWidth() {
        return this.cellWidth;
    }

    @Override
    public int lc2h$cellHeight() {
        return this.cellHeight;
    }

    @Inject(method = "fillSlice", at = @At("HEAD"))
    private void lc2h$noteSkipSlice(boolean firstSlice, int cellX, CallbackInfo ci) {
        this.lc2h$sliceCellX = cellX - this.firstCellX;
    }

    @Redirect(method = "fillSlice",
        at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/levelgen/NoiseChunk$NoiseInterpolator;fillArray([DLnet/minecraft/world/level/levelgen/DensityFunction$ContextProvider;)V"))
    private void lc2h$fillSliceColumn(NoiseChunk.NoiseInterpolator interpolator, double[] values,
                                      DensityFunction.ContextProvider provider) {
        if (this.lc2h$lazyColumn && this.lc2h$lazyCount < this.lc2h$lazyValues.length) {
            this.lc2h$lazyValues[this.lc2h$lazyCount] = values;
            this.lc2h$lazyFillers[this.lc2h$lazyCount++] = interpolator.wrapped();
            return;
        }
        NoiseFillSkip.Plan plan = this.lc2h$fillPlan;
        if (plan == null) {
            interpolator.fillArray(values, provider);
            return;
        }
        plan.fill(interpolator, values, provider, this.lc2h$sliceCellX,
            Math.floorDiv(this.cellStartBlockZ, this.cellWidth) - this.firstCellZ);
    }
}
