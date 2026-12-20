package org.admany.lc2h.mixin.minecraft.worldgen;

import net.minecraft.core.Registry;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.NoiseChunk;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.SurfaceRules;
import net.minecraft.world.level.levelgen.SurfaceSystem;
import net.minecraft.world.level.levelgen.WorldGenerationContext;
import org.admany.lc2h.worldgen.surface.SurfaceDeepSkip;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(SurfaceSystem.class)
public abstract class MixinSurfaceSystemDeepSkip {
    private static final String BUILD_SURFACE =
        "buildSurface(Lnet/minecraft/world/level/levelgen/RandomState;Lnet/minecraft/world/level/biome/BiomeManager;Lnet/minecraft/core/Registry;ZLnet/minecraft/world/level/levelgen/WorldGenerationContext;Lnet/minecraft/world/level/chunk/ChunkAccess;Lnet/minecraft/world/level/levelgen/NoiseChunk;Lnet/minecraft/world/level/levelgen/SurfaceRules$RuleSource;)V";

    @Shadow @Final private BlockState defaultBlock;

    @Inject(method = BUILD_SURFACE, at = @At("HEAD"))
    private void lc2h$beginSurface(RandomState randomState, BiomeManager biomeManager, Registry<Biome> biomes, boolean legacy,
                                   WorldGenerationContext context, ChunkAccess chunk, NoiseChunk noiseChunk,
                                   SurfaceRules.RuleSource rule, CallbackInfo ci) {
        SurfaceDeepSkip.begin(rule, context);
    }

    @Inject(method = BUILD_SURFACE, at = @At("RETURN"))
    private void lc2h$endSurface(RandomState randomState, BiomeManager biomeManager, Registry<Biome> biomes, boolean legacy,
                                 WorldGenerationContext context, ChunkAccess chunk, NoiseChunk noiseChunk,
                                 SurfaceRules.RuleSource rule, CallbackInfo ci) {
        SurfaceDeepSkip.end();
    }

    @Redirect(
        method = BUILD_SURFACE,
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/levelgen/SurfaceRules$RuleSource;apply(Ljava/lang/Object;)Ljava/lang/Object;"))
    private Object lc2h$captureRule(SurfaceRules.RuleSource source, Object context) {
        @SuppressWarnings({"rawtypes", "unchecked"})
        Object surfaceRule = ((java.util.function.Function) source).apply(context);
        SurfaceDeepSkip.capture(SurfaceDeepSkip.state(), context, surfaceRule, this.defaultBlock);
        return surfaceRule;
    }

    @Redirect(
        method = BUILD_SURFACE,
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/chunk/ChunkAccess;getMinBuildHeight()I"))
    private int lc2h$deadVanillaLoop(ChunkAccess chunk) {
        SurfaceDeepSkip.State state = SurfaceDeepSkip.state();
        return state.fast && !state.verify ? Integer.MAX_VALUE : chunk.getMinBuildHeight();
    }
}
