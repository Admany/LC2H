package org.admany.lc2h.mixin.lostcities.building;

import mcjty.lostcities.api.LostChunkCharacteristics;
import mcjty.lostcities.varia.ChunkCoord;
import mcjty.lostcities.worldgen.IDimensionInfo;
import mcjty.lostcities.worldgen.lost.BuildingInfo;
import org.admany.lc2h.worldgen.lostcities.BuildingInfoSnapshotStore;
import org.admany.lc2h.worldgen.lostcities.ChunkRoleProbe;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = BuildingInfo.class, remap = false)
public abstract class MixinPlannedBuildingInfo {
    @Inject(method = "getChunkCharacteristics", at = @At("RETURN"))
    private static void lc2h$rememberPlannedCharacteristics(ChunkCoord coord, IDimensionInfo provider,
                                                              CallbackInfoReturnable<LostChunkCharacteristics> cir) {
        LostChunkCharacteristics characteristics = cir.getReturnValue();
        BuildingInfoSnapshotStore.Snapshot known = BuildingInfoSnapshotStore.get(coord);
        if (characteristics != null && (known == null || known.characteristics() != characteristics)) {
            ChunkRoleProbe.rememberCharacteristics(coord, characteristics);
        }
    }
}
