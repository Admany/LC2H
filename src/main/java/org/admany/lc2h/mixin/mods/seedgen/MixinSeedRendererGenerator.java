package org.admany.lc2h.mixin.mods.seedgen;

import org.admany.lc2h.compat.seedgen.DhSeedColumns;
import org.admany.lc2h.compat.seedgen.SeedBound;
import org.admany.lc2h.compat.seedgen.SeedGenerationCompat;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.function.Consumer;

@Pseudo
@Mixin(targets = "mobius.seedrenderer.dh.SeedWorldGenerator", remap = false)
public abstract class MixinSeedRendererGenerator implements SeedBound {
    @Unique
    private SeedGenerationCompat.Context lc2h$context;
    @Unique private boolean lc2h$dedicatedServer;
    @Shadow private volatile net.minecraft.core.Registry<net.minecraft.world.level.biome.Biome> renderBiomes;

    @Override
    public SeedGenerationCompat.Context lc2h$seedContext() {
        return lc2h$context;
    }

    @Override
    public void lc2h$seedContext(SeedGenerationCompat.Context context) {
        lc2h$context = context;
        var level = context == null ? null : context.level();
        lc2h$dedicatedServer = level != null && level.getServer().isDedicatedServer();
    }

    @Inject(method = "renderBiomes", at = @At("HEAD"), cancellable = true, require = 0)
    private void lc2h$serverBiomeRegistry(CallbackInfoReturnable<net.minecraft.core.Registry<net.minecraft.world.level.biome.Biome>> callback) {
        if (lc2h$dedicatedServer) callback.setReturnValue(renderBiomes);
    }

    @Inject(method = "createOrNull(Lcom/seibel/distanthorizons/api/interfaces/world/IDhApiLevelWrapper;Lmobius/seedrenderer/dh/WorldBasis;)Lmobius/seedrenderer/dh/SeedWorldGenerator;",
        at = @At("RETURN"), require = 0)
    private static void lc2h$bind(@Coerce Object wrapper, @Coerce Object basis, CallbackInfoReturnable<Object> callback) {
        SeedGenerationCompat.bindBasis(callback.getReturnValue(), basis);
    }

    @Inject(method = "generate", at = @At("HEAD"), require = 0)
    private void lc2h$enter(CallbackInfo callback) {
        SeedGenerationCompat.enter(this);
    }

    @Inject(method = "generate", at = @At("RETURN"), require = 0)
    private void lc2h$leave(CallbackInfo callback) {
        SeedGenerationCompat.leave();
    }

    @Redirect(method = "generate", at = @At(value = "INVOKE",
        target = "Ljava/util/function/Consumer;accept(Ljava/lang/Object;)V"), require = 0)
    private void lc2h$overlay(Consumer<Object> consumer, Object data, int chunkX, int chunkZ, int posX, int posZ,
                              byte detail, @Coerce Object source, Consumer<Object> originalConsumer) {
        DhSeedColumns.overlay(this, data, chunkX, chunkZ, detail);
        if (lc2h$context != null && org.admany.lc2h.config.ConfigManager.CITY_BLEND_ENABLED
            && data instanceof com.seibel.distanthorizons.core.dataObjects.fullData.sources.FullDataSourceV2 provisional) {
            java.util.Arrays.fill(provisional.columnGenerationSteps.elements(), 0, provisional.columnGenerationSteps.size(),
                com.seibel.distanthorizons.api.enums.worldGeneration.EDhApiWorldGenerationStep.SURFACE.value);
        }
        consumer.accept(data);
        org.admany.lc2h.compat.preview.DhStructurePreview.onSurface(this, data, chunkX, chunkZ, detail);
    }
}
