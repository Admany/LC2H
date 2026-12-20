package org.admany.lc2h.mixin.mods.dh;

import org.admany.lc2h.compat.DhRoughTerrainPreview;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "com.seibel.distanthorizons.common.wrappers.worldGeneration.DhRoughSurfaceGenerator_forge", remap = false)
public abstract class MixinDhRoughSurfaceGenerator {
    @Redirect(method = "generateSurface", at = @At(value = "INVOKE",
        target = "Ljava/util/function/Consumer;accept(Ljava/lang/Object;)V"), require = 0)
    private void lc2h$publishStructurePreview(java.util.function.Consumer<Object> consumer, Object data,
        int chunkX, int chunkZ, int posX, int posZ, byte detail, @Coerce Object source,
        @Coerce Object mode, java.util.function.Consumer<Object> originalConsumer) {
        org.admany.lc2h.compat.preview.DhStructurePreview.onSurface(this, data, chunkX, chunkZ, detail);
        consumer.accept(data);
    }
    @Inject(method = "findSurfaceHeight", at = @At("RETURN"), cancellable = true, require = 0)
    private static void lc2h$approximateCitySurface(@Coerce Object parameters, @Coerce Object level,
                                                  int x, int z, CallbackInfoReturnable<Integer> callback) {
        callback.setReturnValue(DhRoughTerrainPreview.adjust(level, x, z, callback.getReturnValueI()));
    }
}
