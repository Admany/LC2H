package org.admany.lc2h.mixin.lostcities.highway;

import mcjty.lostcities.worldgen.highway.HighwayPlanningService;
import mcjty.lostcities.worldgen.highway.IntercityHighwayPlanner;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.concurrent.Executor;
import java.util.concurrent.ForkJoinPool;

@Mixin(value = HighwayPlanningService.class, remap = false)
public abstract class MixinHighwayPlanningServicePool {
    private static final int POOL_THREADS = Math.max(2, Math.min(64,
        Integer.getInteger("lc2h.highway.planningThreads",
            Math.max(4, org.admany.lc2h.concurrency.CpuBudget.WORKERS))));

    @Shadow @Final @Mutable
    private Executor executor;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void lc2h$widenPlanningPool(IntercityHighwayPlanner planner, CallbackInfo ci) {
        Executor previous = this.executor;
        if (previous instanceof ForkJoinPool pool && pool.getParallelism() >= POOL_THREADS) {
            return;
        }
        this.executor = new ForkJoinPool(POOL_THREADS);
        if (previous instanceof ForkJoinPool pool) {
            pool.shutdown();
        }
    }
}
