package org.admany.lc2h.mixin.lostcities.worldgen;

import mcjty.lostcities.worldgen.NoiseChunkOpt;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.DensityFunctions;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.NoiseSettings;
import net.minecraft.world.level.levelgen.RandomState;
import org.admany.lc2h.worldgen.async.generator.AsyncNoiseGenerator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.function.Function;

@Mixin(NoiseChunkOpt.class)
public class MixinNoiseChunkOpt {
    private static final boolean ENABLE_ASYNC_NOISE_WARMUP =
        Boolean.parseBoolean(System.getProperty("lc2h.noise.async_warmup", "false"));

    private static final boolean USE_IDENTITY_WRAP =

        Boolean.parseBoolean(System.getProperty("lc2h.noise.identity_wrap", "true"));

    private static final int IDENTITY_INITIAL_CAPACITY = Math.max(64, Math.min(8192,
        Integer.getInteger("lc2h.noise.identityInitialCapacity", 1024)));

    @Unique
    private static volatile int LEARNED_CAPACITY = 0;

    @Unique
    private Map<DensityFunction, DensityFunction> lc2h$identityWrapped;

    @Inject(method = "optimizeNoise", at = @At("HEAD"), remap = false, require = 0, expect = 0)
    private void asyncOptimizeNoise(int chunkX, int chunkZ, CallbackInfo ci) {
        if (!ENABLE_ASYNC_NOISE_WARMUP) {
            return;
        }
        AsyncNoiseGenerator.generateNoiseAsync(chunkX, chunkZ);
    }

    @Inject(method = "<init>", at = @At("RETURN"), remap = false)
    private void lc2h$useIdentityWrapMap(int cellCountXZ,
                                         RandomState randomState,
                                         int chunkX,
                                         int chunkZ,
                                         NoiseSettings noiseSettings,
                                         DensityFunctions.BeardifierOrMarker beardifier,
                                         NoiseGeneratorSettings noiseGeneratorSettings,
                                         NoiseChunkOpt.FluidStatusV fluidStatus,
                                         CallbackInfo ci) {
        Map<DensityFunction, DensityFunction> identity = lc2h$identityWrapped;
        if (identity != null) {
            int size = identity.size();
            int seen = LEARNED_CAPACITY;
            if (size > seen) {
                LEARNED_CAPACITY = Math.min(1 << 16, size + (size >> 3) + 16);
            }
        }
    }

    @Redirect(
        method = "wrap",
        at = @At(
            value = "INVOKE",
            target = "Ljava/util/Map;computeIfAbsent(Ljava/lang/Object;Ljava/util/function/Function;)Ljava/lang/Object;"
        ),
        remap = false
    )
    private Object lc2h$wrapWithIdentityCache(Map<DensityFunction, DensityFunction> map,
                                              Object key,
                                              Function<Object, Object> mappingFunction) {
        if (!USE_IDENTITY_WRAP) {
            return map.computeIfAbsent((DensityFunction) key, k -> (DensityFunction) mappingFunction.apply(k));
        }

        Map<DensityFunction, DensityFunction> identity = lc2h$identityWrapped;
        if (identity == null) {
            identity = new IdentityHashMap<>(Math.max(IDENTITY_INITIAL_CAPACITY, LEARNED_CAPACITY));
            lc2h$identityWrapped = identity;
        }
        DensityFunction dfKey = (DensityFunction) key;
        DensityFunction cached = identity.get(dfKey);
        if (cached != null) {
            return cached;
        }
        DensityFunction created = (DensityFunction) mappingFunction.apply(dfKey);
        identity.put(dfKey, created);
        return created;
    }
}
