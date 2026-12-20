package org.admany.lc2h.neoforge.mixin.minecraft.worldgen;

import net.minecraft.world.level.chunk.ChunkAccess;
import org.admany.lc2h.neoforge.worldgen.surface.Lc2hSurfaceContext;
import org.admany.lc2h.neoforge.worldgen.surface.SurfaceDeepSkip;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "net.minecraft.world.level.levelgen.SurfaceRules$Context")
public abstract class MixinSurfaceRulesContextUpdateY implements Lc2hSurfaceContext {
    @Shadow @Final ChunkAccess chunk;

    @Shadow
    protected abstract void updateXZ(int x, int z);

    @Shadow
    protected abstract void updateY(int stoneDepthAbove, int stoneDepthBelow, int waterHeight, int y);

    @Shadow
    protected abstract int getMinSurfaceLevel();

    @Inject(method = "updateXZ(II)V", at = @At("RETURN"))
    private void lc2h$afterUpdateXZ(int x, int z, CallbackInfo ci) {
        SurfaceDeepSkip.State state = SurfaceDeepSkip.state();
        if (state.fast && state.context == (Object) this) {
            SurfaceDeepSkip.column(state, x, z);
        }
    }

    @Override
    public void lc2h$updateXZ(int x, int z) {
        this.updateXZ(x, z);
    }

    @Override
    public void lc2h$updateY(int stoneDepthAbove, int stoneDepthBelow, int waterHeight, int x, int y, int z) {
        this.updateY(stoneDepthAbove, stoneDepthBelow, waterHeight, y);
    }

    @Override
    public int lc2h$minSurfaceLevel() {
        return this.getMinSurfaceLevel();
    }

    @Override
    public ChunkAccess lc2h$chunk() {
        return this.chunk;
    }
}
