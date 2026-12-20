package org.admany.lc2h.mixin.lostcities.palette;

import mcjty.lostcities.worldgen.GenerationContext;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.WorldGenLevel;
import org.admany.lc2h.worldgen.PaletteDrawProbe;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = GenerationContext.class, remap = false)
public abstract class MixinGenerationContextDrawProbe {
    @Shadow @Final private static ThreadLocal<GenerationContext> CURRENT;

    @Inject(method = "open", at = @At("RETURN"), remap = false)
    private static void lc2h$opened(WorldGenLevel level, long seed, ResourceKey<Level> dimension, int chunkX, int chunkZ,
                                    CallbackInfoReturnable<GenerationContext.Scope> cir) {
        PaletteDrawProbe.opened(CURRENT.get(), chunkX, chunkZ);
    }

    @Inject(method = "nextPaletteIndex", at = @At("HEAD"), remap = false)
    private static void lc2h$draw(CallbackInfoReturnable<Integer> cir) {
        PaletteDrawProbe.draw(CURRENT.get());
    }
}
