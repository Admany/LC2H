package org.admany.lc2h.mixin.minecraft.worldgen;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.chunk.ChunkAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ChunkAccess.class)
public abstract class MixinSeedGenPostProcessing {
    @Inject(method = "markPosForPostprocessing", at = @At("HEAD"), cancellable = true, require = 0)
    private void lc2h$skipSeedGenPlaceholderWarning(BlockPos pos, CallbackInfo callback) {
        if (!Thread.currentThread().getName().startsWith("DH-World Gen Thread")) return;
        for (StackTraceElement frame : Thread.currentThread().getStackTrace()) {
            if (frame.getClassName().equals("mobius.seedrenderer.dh.TreeGrower") && frame.getMethodName().equals("paint")) {
                callback.cancel();
                return;
            }
        }
    }
}
