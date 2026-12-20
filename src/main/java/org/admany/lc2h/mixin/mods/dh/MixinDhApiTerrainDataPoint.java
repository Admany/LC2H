package org.admany.lc2h.mixin.mods.dh;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import com.seibel.distanthorizons.api.objects.data.DhApiTerrainDataPoint;
import com.seibel.distanthorizons.api.interfaces.block.IDhApiBlockStateWrapper;
import com.seibel.distanthorizons.api.interfaces.block.IDhApiBiomeWrapper;

@Pseudo
@Mixin(targets = "com.seibel.distanthorizons.api.objects.data.DhApiTerrainDataPoint", remap = false)
public abstract class MixinDhApiTerrainDataPoint {
    @Inject(method = "create", at = @At("HEAD"), cancellable = true)
    private static void lc2h$clampTerrainY(byte detail, int blockLight, int skyLight, int bottom, int top,
        IDhApiBlockStateWrapper block, IDhApiBiomeWrapper biome,
        CallbackInfoReturnable<DhApiTerrainDataPoint> callback) {
        int low = Math.max(0, Math.min(4095, Math.min(bottom, top)));
        int high = Math.max(0, Math.min(4095, Math.max(bottom, top)));
        if (low != bottom || high != top)
            callback.setReturnValue(DhApiTerrainDataPoint.create(detail, blockLight, skyLight, low, high, block, biome));
    }
}
