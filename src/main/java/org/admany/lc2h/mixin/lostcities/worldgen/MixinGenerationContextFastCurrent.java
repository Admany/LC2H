package org.admany.lc2h.mixin.lostcities.worldgen;

import org.admany.lc2h.util.FastThreadLocal;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Pseudo
@Mixin(targets = "mcjty.lostcities.worldgen.GenerationContext", remap = false)
public class MixinGenerationContextFastCurrent {
    @Redirect(
            method = "<clinit>",
            at = @At(value = "NEW", target = "java/lang/ThreadLocal"),
            require = 0, expect = 0
    )
    private static ThreadLocal<?> lc2h$fastCurrent() {
        return new FastThreadLocal<>();
    }
}
