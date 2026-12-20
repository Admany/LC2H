package org.admany.lc2h.mixin.minecraft.worldgen;

import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.SurfaceSystem;
import org.admany.lc2h.worldgen.noise.ChunkZoomBiomeManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(SurfaceSystem.class)
public abstract class MixinSurfaceSystemBiomeCache {
    @ModifyVariable(
        method = "buildSurface(Lnet/minecraft/world/level/levelgen/RandomState;Lnet/minecraft/world/level/biome/BiomeManager;Lnet/minecraft/core/Registry;ZLnet/minecraft/world/level/levelgen/WorldGenerationContext;Lnet/minecraft/world/level/chunk/ChunkAccess;Lnet/minecraft/world/level/levelgen/NoiseChunk;Lnet/minecraft/world/level/levelgen/SurfaceRules$RuleSource;)V",
        at = @At("HEAD"),
        argsOnly = true)
    private BiomeManager lc2h$cacheZoomedBiomes(BiomeManager manager,
                                                net.minecraft.world.level.levelgen.RandomState randomState,
                                                BiomeManager sameManager,
                                                net.minecraft.core.Registry<?> biomes,
                                                boolean useLegacyRandom,
                                                net.minecraft.world.level.levelgen.WorldGenerationContext context,
                                                ChunkAccess chunk,
                                                net.minecraft.world.level.levelgen.NoiseChunk noiseChunk,
                                                net.minecraft.world.level.levelgen.SurfaceRules.RuleSource rule) {
        return ChunkZoomBiomeManager.wrap(manager, chunk);
    }
}
