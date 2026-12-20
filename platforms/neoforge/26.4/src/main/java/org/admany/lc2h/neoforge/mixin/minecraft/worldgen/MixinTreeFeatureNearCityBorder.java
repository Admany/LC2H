package org.admany.lc2h.neoforge.mixin.minecraft.worldgen;

import mcjty.lostcities.setup.Registration;
import mcjty.lostcities.worldgen.IDimensionInfo;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.feature.TreeFeature;
import org.admany.lc2h.neoforge.worldgen.lostcities.DeferredTreeCaptureContext;
import org.admany.lc2h.neoforge.worldgen.lostcities.DeferredTreeQueue;
import org.admany.lc2h.neoforge.worldgen.lostcities.TreeCapturePolicy;
import org.admany.lc2h.neoforge.worldgen.lostcities.TreeCompatTracker;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(TreeFeature.class)
public class MixinTreeFeatureNearCityBorder {
    @Inject(method = "place", at = @At("HEAD"), cancellable = true)
    private void lc2h$deferTreesNearCityBorder(WorldGenLevel level,
                                               ChunkGenerator generator,
                                               RandomSource random,
                                               BlockPos origin,
                                               CallbackInfoReturnable<Boolean> cir) {
        if (org.admany.lc2h.neoforge.compat.seedgen.SeedGenerationCompat.isSyntheticWorld(level)) {
            org.admany.lc2h.neoforge.compat.seedgen.SeedGenerationCompat.syntheticTree();
            return;
        }
        DeferredTreeCaptureContext.clear();
        if (DeferredTreeQueue.isReplaying() || level == null || origin == null) {
            return;
        }
        IDimensionInfo dimInfo;
        try {
            dimInfo = Registration.LOSTCITY_FEATURE.get().getDimensionInfo(level);
        } catch (Throwable ignored) {
            return;
        }
        if (dimInfo == null) {
            return;
        }
        ResourceKey<Level> dim = dimInfo.getType();
        if (dim == null) {
            return;
        }
        ServerLevel serverLevel = level.getLevel();
        TreeCapturePolicy.Decision decision = TreeCapturePolicy.decideAt(
            serverLevel, origin, lc2h$estimateTreeFootprint(level, origin));
        if (decision == TreeCapturePolicy.Decision.REJECT) {
            cir.setReturnValue(false);
            return;
        }
        if (decision == TreeCapturePolicy.Decision.CAPTURE) {
            if (DeferredTreeQueue.isDeferredReplayEnabled()) {
                DeferredTreeCaptureContext.begin(origin, dim, level.getSeed(),
                    DeferredTreeCaptureContext.CaptureSource.VANILLA_TREE);
            } else {
                cir.setReturnValue(false);
            }
        }
    }

    @Unique
    private int lc2h$estimateTreeFootprint(WorldGenLevel level, BlockPos origin) {
        TreeFeature self = (TreeFeature) (Object) this;
        long seed = level.getSeed()
            ^ ((long) origin.getX() * 341873128712L)
            ^ ((long) origin.getY() * 132897987541L)
            ^ ((long) origin.getZ() * 42317861L);
        try {
            int treeHeight = self.trunkPlacer().getTreeHeight(RandomSource.create(seed));
            int foliageHeight = self.foliagePlacer().foliageHeight(
                RandomSource.create(seed ^ 0x9E3779B97F4A7C15L), treeHeight, self);
            int radius = 2;
            int samples = Math.max(1, Math.min(96, foliageHeight + 2));
            for (int layer = 0; layer < samples; layer++) {
                radius = Math.max(radius, self.foliagePlacer().foliageRadius(
                    RandomSource.create(seed + layer * 0x632BE59BD9B4E019L), layer));
            }
            return Math.max(4, Math.min(64, radius + 2));
        } catch (Throwable ignored) {
            return 6;
        }
    }

    @Inject(method = "place", at = @At("RETURN"), cancellable = true)
    private void lc2h$finalizeDeferredTreeCapture(WorldGenLevel level,
                                                  ChunkGenerator generator,
                                                  RandomSource random,
                                                  BlockPos origin,
                                                  CallbackInfoReturnable<Boolean> cir) {
        if (org.admany.lc2h.neoforge.compat.seedgen.SeedGenerationCompat.isSyntheticWorld(level)) {
            return;
        }
        DeferredTreeCaptureContext.CapturedTree captured = DeferredTreeCaptureContext.finish();
        if (captured == null) {
            return;
        }
        if (!DeferredTreeQueue.isDeferredReplayEnabled()) {
            cir.setReturnValue(false);
            return;
        }
        if (!cir.getReturnValue() || captured.blocks().isEmpty()) {
            return;
        }
        TreeCompatTracker.recordCapture(captured.source(), captured.blocks().size());
        DeferredTreeQueue.enqueue(
            captured.dim(),
            DeferredTreeQueue.PendingTree.captured(captured.origin(), captured.blocks(), captured.dim(), captured.seed(), captured.source())
        );
        cir.setReturnValue(true);
    }
}