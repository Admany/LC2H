package org.admany.lc2h.mixin.minecraft.worldgen;

import net.minecraft.world.level.block.state.BlockState;
import org.admany.lc2h.worldgen.surface.SurfaceColumnPass;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

@Mixin(targets = "net.minecraft.world.level.levelgen.SurfaceRules$SequenceRule")
abstract class MixinSurfaceSequenceRuleNoIterator {
    @Shadow
    private List<?> rules;

    @Inject(method = "tryApply(III)Lnet/minecraft/world/level/block/state/BlockState;", at = @At("HEAD"), cancellable = true)
    private void lc2h$indexed(int x, int y, int z, CallbackInfoReturnable<BlockState> cir) {
        List<?> list = this.rules;
        for (int i = 0, n = list.size(); i < n; i++) {
            BlockState state = SurfaceColumnPass.tryApply(list.get(i), x, y, z);
            if (state != null) {
                cir.setReturnValue(state);
                return;
            }
        }
        cir.setReturnValue(null);
    }
}