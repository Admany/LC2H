package org.admany.lc2h.mixin.minecraft;

import net.minecraft.Util;
import org.admany.lc2h.concurrency.CpuBudget;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(Util.class)
public abstract class MixinUtilWorkerBudget {
    @Redirect(method = "makeExecutor", at = @At(value = "INVOKE", target = "Ljava/lang/Runtime;availableProcessors()I"))
    private static int lc2h$workerBudget(Runtime runtime) {
        return CpuBudget.WORKERS;
    }
}
