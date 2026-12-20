package org.admany.lc2h.mixin.lostcities.building;

import mcjty.lostcities.worldgen.lost.BuildingInfo;
import org.admany.lc2h.compat.preview.CityStructurePreview;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = BuildingInfo.class, remap = false)
public abstract class MixinBuildingInfoPreview {
    @Inject(method = "<init>", at = @At("RETURN"), require = 0)
    private void lc2h$capturePreview(CallbackInfo callback) {
        CityStructurePreview.capture((BuildingInfo) (Object) this);
    }
}
