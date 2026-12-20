package org.admany.lc2h.mixin.lostcities.street;

import mcjty.lostcities.worldgen.street.HierarchicalStreetPlanner;
import mcjty.lostcities.worldgen.street.StreetPlannerSettings;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import org.admany.lc2h.worldgen.lostcities.StreetLayoutEntry;
import java.util.concurrent.atomic.AtomicReferenceArray;

@Mixin(value = HierarchicalStreetPlanner.class, remap = false)
public abstract class MixinHierarchicalStreetPlannerLayoutCache {
    @Unique
    private static final boolean LC2H_ENABLED =
        !"false".equalsIgnoreCase(System.getProperty("lc2h.lc.streetLayoutCache", "true")) && !lc2h$upstreamHasCache();
    @Unique
    private static final int LC2H_SLOTS = 1 << 14;

    @Unique
    private static boolean lc2h$upstreamHasCache() {
        try {
            HierarchicalStreetPlanner.class.getDeclaredField("layoutCache");
            return true;
        } catch (ReflectiveOperationException absent) {
            return false;
        }
    }

    @Shadow @Final private StreetPlannerSettings settings;
    @Shadow @Final private int primaryOffsetX;
    @Shadow @Final private int primaryOffsetZ;

    @Unique
    private final AtomicReferenceArray<StreetLayoutEntry> lc2h$layouts = new AtomicReferenceArray<>(LC2H_SLOTS);

    @Unique
    private long lc2h$layoutKey(int chunkX, int chunkZ) {
        long candidateX = Math.floorDiv((long) chunkX - (long) this.primaryOffsetX, this.settings.primarySpacingX());
        long candidateZ = Math.floorDiv((long) chunkZ - (long) this.primaryOffsetZ, this.settings.primarySpacingZ());
        return (candidateX << 32) | (candidateZ & 0xFFFFFFFFL);
    }

    @Unique
    private static int lc2h$slot(long key) {
        long h = key * 0x9E3779B97F4A7C15L;
        return (int) (h >>> 50) & (LC2H_SLOTS - 1);
    }

    @Inject(method = "getBlockLayout", at = @At("HEAD"), cancellable = true, remap = false)
    private void lc2h$cachedLayout(int chunkX, int chunkZ,
                                   CallbackInfoReturnable<HierarchicalStreetPlanner.BlockLayout> cir) {
        if (!LC2H_ENABLED) {
            return;
        }
        long key = lc2h$layoutKey(chunkX, chunkZ);
        StreetLayoutEntry entry = lc2h$layouts.get(lc2h$slot(key));
        if (entry != null && entry.key() == key) {
            cir.setReturnValue(entry.layout());
        }
    }

    @Inject(method = "getBlockLayout", at = @At("RETURN"), remap = false)
    private void lc2h$storeLayout(int chunkX, int chunkZ,
                                  CallbackInfoReturnable<HierarchicalStreetPlanner.BlockLayout> cir) {
        if (!LC2H_ENABLED) {
            return;
        }
        HierarchicalStreetPlanner.BlockLayout layout = cir.getReturnValue();
        if (layout == null) {
            return;
        }
        long key = lc2h$layoutKey(chunkX, chunkZ);
        lc2h$layouts.set(lc2h$slot(key), new StreetLayoutEntry(key, layout));
    }
}
