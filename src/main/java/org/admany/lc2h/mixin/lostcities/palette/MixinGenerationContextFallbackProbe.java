package org.admany.lc2h.mixin.lostcities.palette;

import mcjty.lostcities.worldgen.GenerationContext;
import org.admany.lc2h.LC2H;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

@Mixin(value = GenerationContext.class, remap = false)
public abstract class MixinGenerationContextFallbackProbe {
    @Shadow @Final private static ThreadLocal<GenerationContext> CURRENT;

    private static final Set<String> LC2H_SEEN = ConcurrentHashMap.newKeySet();
    private static final AtomicLong LC2H_FALLBACK_DRAWS = new AtomicLong();

    @Inject(method = "nextPaletteIndex", at = @At("HEAD"), remap = false)
    private static void lc2h$probeFallback(CallbackInfoReturnable<Integer> cir) {
        if (CURRENT.get() != null) {
            return;
        }
        long n = LC2H_FALLBACK_DRAWS.incrementAndGet();
        StackTraceElement[] stack = new Throwable().getStackTrace();
        StringBuilder key = new StringBuilder();
        for (int i = 1; i < Math.min(stack.length, 14); i++) {
            key.append("\n    at ").append(stack[i]);
        }
        String path = key.toString();
        if (LC2H_SEEN.size() < 64 && LC2H_SEEN.add(path)) {
            LC2H.LOGGER.warn("LC2H_PALETTE_FALLBACK thread={} draws={} path:{}", Thread.currentThread().getName(), n, path);
        }
    }
}
