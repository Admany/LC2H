package org.admany.lc2h.mixin.mods.seedgen;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "mobius.voxyseedgen.terrain.ModStructures$World", remap = false)
public abstract class MixinVoxyModStructures {
    @Inject(method = "generate", at = @At("RETURN"), cancellable = true, require = 0)
    private void lc2h$filterStart(@Coerce Object entry, net.minecraft.world.level.ChunkPos pos,
            org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<net.minecraft.world.level.levelgen.structure.StructureStart> callback) {
        callback.setReturnValue(org.admany.lc2h.compat.seedgen.SeedStructureFilter.filterStart(callback.getReturnValue()));
    }
    @Inject(method = "collect", at = @At("RETURN"), require = 0)
    private void lc2h$filterCollisions(@Coerce Object sampler, int x, int z, int width, java.util.List<?> placements, CallbackInfo callback) {
        org.admany.lc2h.compat.seedgen.SeedStructureFilter.filter(placements);
    }
}
