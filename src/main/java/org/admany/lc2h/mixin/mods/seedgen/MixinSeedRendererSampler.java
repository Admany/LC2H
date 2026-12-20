package org.admany.lc2h.mixin.mods.seedgen;

import org.admany.lc2h.compat.seedgen.SeedGenerationCompat;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "mobius.seedrenderer.sample.SeedColumnSampler", remap = false)
public abstract class MixinSeedRendererSampler {
    @Inject(method = "surfaceHeight(IILmobius/seedrenderer/sample/SampleQuality;I)I",
        at = @At("RETURN"), cancellable = true, require = 0)
    private void lc2h$stepped(int x, int z, @Coerce Object quality, int step, CallbackInfoReturnable<Integer> callback) {
        callback.setReturnValue(SeedGenerationCompat.height(x, z, callback.getReturnValueI()));
    }

    @Inject(method = "surfaceHeight(IILmobius/seedrenderer/sample/SampleQuality;)I",
        at = @At("RETURN"), cancellable = true, require = 0)
    private void lc2h$plain(int x, int z, @Coerce Object quality, CallbackInfoReturnable<Integer> callback) {
        callback.setReturnValue(SeedGenerationCompat.height(x, z, callback.getReturnValueI()));
    }
}
