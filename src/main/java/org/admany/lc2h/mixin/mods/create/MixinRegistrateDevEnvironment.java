package org.admany.lc2h.mixin.mods.create;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "com.tterrag.registrate.AbstractRegistrate", remap = false)
public abstract class MixinRegistrateDevEnvironment {
    @Inject(method = "isDevEnvironment", at = @At("HEAD"), cancellable = true, remap = false)
    private static void lc2h$disableRegistrateStrictDevMode(CallbackInfoReturnable<Boolean> cir) {
        cir.setReturnValue(false);
    }
}
