package org.admany.lc2h.mixin.mods.seedgen;

import org.admany.lc2h.compat.seedgen.SeedBound;
import org.admany.lc2h.compat.seedgen.SeedGenerationCompat;
import org.admany.lc2h.compat.seedgen.VoxySeedColumns;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "mobius.voxyseedgen.terrain.SeedTerrain", remap = false)
public abstract class MixinVoxySeedTerrain implements SeedBound {
    @Unique
    private SeedGenerationCompat.Context lc2h$context;

    @Override
    public SeedGenerationCompat.Context lc2h$seedContext() {
        return lc2h$context;
    }

    @Override
    public void lc2h$seedContext(SeedGenerationCompat.Context context) {
        lc2h$context = context;
    }

    @Inject(method = "createOrNull(Lmobius/voxyseedgen/terrain/WorldBasis;)Lmobius/voxyseedgen/terrain/SeedTerrain;",
        at = @At("RETURN"), require = 0)
    private static void lc2h$bind(@Coerce Object basis, CallbackInfoReturnable<Object> callback) {
        SeedGenerationCompat.bindBasis(callback.getReturnValue(), basis);
    }

    @Inject(method = "buildTile", at = @At("HEAD"), require = 0)
    private void lc2h$enter(CallbackInfoReturnable<Boolean> callback) {
        SeedGenerationCompat.enter(this);
    }

    @Inject(method = "buildTile", at = @At("RETURN"), require = 0)
    private void lc2h$leave(CallbackInfoReturnable<Boolean> callback) {
        SeedGenerationCompat.leave();
    }

    @Redirect(method = {"eachColumn", "eachCoarseColumn"}, at = @At(value = "INVOKE",
        target = "Lmobius/voxyseedgen/terrain/SeedTerrain$ColumnSink;column(IIILmobius/voxyseedgen/terrain/ColumnSpans;)V"),
        require = 0)
    private static void lc2h$overlay(@Coerce Object sink, int x, int z, int stride, @Coerce Object spans) {
        VoxySeedColumns.write(sink, spans, x, z, stride);
    }
}
