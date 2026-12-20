package org.admany.lc2h.neoforge.mixin.minecraft.worldgen;

import mcjty.lostcities.config.LostCityProfile;
import mcjty.lostcities.worldgen.IDimensionInfo;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.blending.Blender;
import org.admany.lc2h.neoforge.compat.DHCompat;
import org.admany.lc2h.neoforge.config.ConfigManager;
import org.admany.lc2h.neoforge.mixin.accessor.minecraft.StructureManagerAccessor;
import org.admany.lc2h.neoforge.util.server.DimensionInfoAccessor;
import org.admany.lc2h.neoforge.worldgen.lostcities.PlannerHotPath;
import org.admany.lc2h.neoforge.worldgen.terrain.CityBlendTarget;
import org.admany.lc2h.neoforge.worldgen.terrain.CityDensityTransform;
import org.admany.lc2h.neoforge.worldgen.terrain.CityShiftField;
import org.admany.lc2h.neoforge.worldgen.terrain.MountainCityBlendDiagnostics;
import org.admany.lc2h.neoforge.worldgen.terrain.NaturalHeightSampler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Set;
import java.util.concurrent.CompletableFuture;

@Mixin(NoiseBasedChunkGenerator.class)
public abstract class MixinNoiseBasedChunkGeneratorTerrainGate {
    @Unique
    private static final ThreadLocal<Boolean> LC2H_BYPASS =
        ThreadLocal.withInitial(() -> Boolean.FALSE);

    @Inject(
        method = "buildTerrain(Lnet/minecraft/world/level/chunk/ChunkAccess;Lnet/minecraft/world/level/levelgen/blending/Blender;Lnet/minecraft/world/level/levelgen/RandomState;Lnet/minecraft/world/level/StructureManager;Lnet/minecraft/world/level/biome/BiomeManager;Lnet/minecraft/server/level/WorldGenRegion;Ljava/util/Set;)Ljava/util/concurrent/CompletableFuture;",
        at = @At("HEAD"),
        cancellable = true
    )
    private void lc2h$awaitTerrainPlanBeforeNoise(ChunkAccess chunk,
                                                   Blender blender,
                                                   RandomState randomState,
                                                   StructureManager structureManager,
                                                   BiomeManager biomeManager,
                                                   WorldGenRegion carverBiomeRegion,
                                                   Set<Holder<Biome>> possibleBiomes,
                                                   CallbackInfoReturnable<CompletableFuture<ChunkAccess>> cir) {
        if (LC2H_BYPASS.get() || !ConfigManager.CITY_BLEND_ENABLED
            || structureManager == null || chunk == null) {
            return;
        }
        MountainCityBlendDiagnostics.gateSeen();
        try {
            LevelAccessor rawLevel = ((StructureManagerAccessor) (Object) structureManager).lc2h$getLevel();
            WorldGenRegion worldGenRegion = rawLevel instanceof WorldGenRegion region ? region : null;
            ServerLevel level = rawLevel instanceof ServerLevel serverLevel
                ? serverLevel
                : worldGenRegion != null
                    ? ((ServerLevelAccessor) worldGenRegion).getLevel()
                    : null;
            if (level == null) {
                return;
            }
            int targetChunkX = chunk.getPos().x();
            int targetChunkZ = chunk.getPos().z();
            MountainCityBlendDiagnostics.gateSeen(level.dimension(), targetChunkX, targetChunkZ);
            IDimensionInfo provider = DimensionInfoAccessor.getForLevel(level);
            if (provider == null) {
                MountainCityBlendDiagnostics.gateDecision(level.dimension(), targetChunkX, targetChunkZ, "NO_PROVIDER");
                return;
            }
            org.admany.lc2h.neoforge.worldgen.lostcities.HighwayPlanningPrefetch.request(
                provider, targetChunkX, targetChunkZ);
            LostCityProfile profile = provider.getProfile();
            NaturalHeightSampler.LevelSampler heights = NaturalHeightSampler.forLevel(level);
            CityShiftField.Context context = CityShiftField.context(provider, profile, heights);
            if (context == null || !context.settings().enabled()) {
                MountainCityBlendDiagnostics.gateDecision(level.dimension(), targetChunkX, targetChunkZ,
                    context == null ? "NO_CONTEXT" : "FIELD_DISABLED");
                return;
            }
            CompletableFuture<Void> plan = CityShiftField.readyForChunk(
                context, targetChunkX, targetChunkZ);
            boolean distantWorldgen = DHCompat.isDistantWorldgen(rawLevel);
            if (!plan.isDone() && distantWorldgen && !PlannerHotPath.shouldAvoidBlocking()) {
                plan.join();
            }
            NoiseBasedChunkGenerator self = (NoiseBasedChunkGenerator) (Object) this;
            if (plan.isDone()) {
                Blender readyBlender = worldGenRegion == null ? blender : CityBlendTarget.with(
                    targetChunkX, targetChunkZ, () -> Blender.of(worldGenRegion));
                if (!lc2h$isActive(readyBlender)) {
                    MountainCityBlendDiagnostics.gateNoRegion();
                    MountainCityBlendDiagnostics.gateDecision(level.dimension(), targetChunkX, targetChunkZ, "NO_REGION");
                    return;
                }
                if (lc2h$isActive(blender)) {
                    MountainCityBlendDiagnostics.gateAlreadyActive();
                }
                MountainCityBlendDiagnostics.gateReadyRebuild();
                MountainCityBlendDiagnostics.gateDecision(level.dimension(), targetChunkX, targetChunkZ,
                    distantWorldgen ? "DH_SYNC_READY_REBUILD" : "READY_REBUILD");
                MountainCityBlendDiagnostics.targetPlan(level.dimension(), targetChunkX, targetChunkZ,
                    CityShiftField.cachedShiftAtChunk(context, targetChunkX, targetChunkZ));
                LC2H_BYPASS.set(Boolean.TRUE);
                try {
                    cir.setReturnValue(self.buildTerrain(chunk, readyBlender, randomState, structureManager,
                        biomeManager, carverBiomeRegion, possibleBiomes));
                } finally {
                    LC2H_BYPASS.remove();
                }
                return;
            }
            MountainCityBlendDiagnostics.gateDeferred();
            MountainCityBlendDiagnostics.gateDecision(level.dimension(), targetChunkX, targetChunkZ, "DEFERRED");
            cir.setReturnValue(plan.thenComposeAsync(ignored -> {
                LC2H_BYPASS.set(Boolean.TRUE);
                try {
                    Blender readyBlender = worldGenRegion == null ? blender : CityBlendTarget.with(
                        targetChunkX, targetChunkZ, () -> Blender.of(worldGenRegion));
                    if (lc2h$isActive(readyBlender)) {
                        MountainCityBlendDiagnostics.gateResumed();
                        MountainCityBlendDiagnostics.gateDecision(level.dimension(), targetChunkX, targetChunkZ, "RESUMED");
                        MountainCityBlendDiagnostics.targetPlan(level.dimension(), targetChunkX, targetChunkZ,
                            CityShiftField.cachedShiftAtChunk(context, targetChunkX, targetChunkZ));
                    } else {
                        MountainCityBlendDiagnostics.gateNoRegion();
                        MountainCityBlendDiagnostics.gateDecision(level.dimension(), targetChunkX, targetChunkZ, "NO_REGION");
                    }
                    return self.buildTerrain(chunk, readyBlender, randomState, structureManager,
                        biomeManager, carverBiomeRegion, possibleBiomes);
                } finally {
                    LC2H_BYPASS.remove();
                }
            }));
        } catch (Throwable ignored) {
            MountainCityBlendDiagnostics.gateFailure();
        }
    }

    @Unique
    private static boolean lc2h$isActive(Blender blender) {
        return blender instanceof CityDensityTransform transform
            && transform.lc2h$isDensityTransformActive();
    }
}
