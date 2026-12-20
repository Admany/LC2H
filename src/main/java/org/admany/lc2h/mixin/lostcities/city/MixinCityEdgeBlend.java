package org.admany.lc2h.mixin.lostcities.city;

import mcjty.lostcities.worldgen.ChunkHeightmap;
import mcjty.lostcities.worldgen.LostCityTerrainFeature;
import mcjty.lostcities.worldgen.lost.BuildingInfo;
import org.admany.lc2h.config.ConfigManager;
import org.admany.lc2h.worldgen.terrain.CityTerrainPlanBridge;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = LostCityTerrainFeature.class, remap = false)
public class MixinCityEdgeBlend {
    @Unique
    private static final boolean LC2H_FLOOR_BRIDGE_ENABLED = Boolean.parseBoolean(
        System.getProperty("lc2h.terrain.floorBridge", "false"));

    @Inject(method = "getMinHeightAt", at = @At("HEAD"), cancellable = true)
    private void lc2h_blendCityEdge(BuildingInfo info, int x, int z, ChunkHeightmap heightmap, CallbackInfoReturnable<Integer> cir) {
        if (!LC2H_FLOOR_BRIDGE_ENABLED || !ConfigManager.CITY_BLEND_ENABLED) {
            return;
        }
        Integer planned = CityTerrainPlanBridge.plannedMinHeight(info);
        if (planned != null) {
            cir.setReturnValue(planned);
        }
    }
}
