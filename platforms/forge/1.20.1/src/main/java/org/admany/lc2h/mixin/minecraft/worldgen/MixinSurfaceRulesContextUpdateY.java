package org.admany.lc2h.mixin.minecraft.worldgen;

import org.admany.lc2h.util.runtime.Lc2hBiomeSupplier;
import java.util.function.Function;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.chunk.ChunkAccess;
import org.admany.lc2h.worldgen.surface.Lc2hSurfaceContext;
import org.admany.lc2h.worldgen.surface.SurfaceDeepSkip;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "net.minecraft.world.level.levelgen.SurfaceRules$Context")
public abstract class MixinSurfaceRulesContextUpdateY implements Lc2hSurfaceContext {
    @Shadow long lastUpdateY;
    @Shadow Supplier<Holder<Biome>> biome;
    @Shadow int blockY;
    @Shadow int waterHeight;
    @Shadow int stoneDepthBelow;
    @Shadow int stoneDepthAbove;
    @Shadow @Final private BlockPos.MutableBlockPos pos;
    @Shadow @Final private Function<BlockPos, Holder<Biome>> biomeGetter;
    @Shadow @Final ChunkAccess chunk;

    @Shadow
    protected abstract void updateXZ(int x, int z);

    @Shadow
    protected abstract void updateY(int stoneDepthAbove, int stoneDepthBelow, int waterHeight, int x, int y, int z);

    @Shadow
    protected abstract int getMinSurfaceLevel();

    @Unique
    private Lc2hBiomeSupplier lc2h$biomeSupplier;

    @Inject(method = "updateY(IIIIII)V", at = @At("HEAD"), cancellable = true)
    private void lc2h$updateYNoAlloc(int stoneDepthAbove, int stoneDepthBelow, int waterHeight, int x, int y, int z, CallbackInfo ci) {
        this.lastUpdateY++;
        Lc2hBiomeSupplier supplier = this.lc2h$biomeSupplier;
        if (supplier == null) {
            supplier = new Lc2hBiomeSupplier(this.biomeGetter, this.pos);
            this.lc2h$biomeSupplier = supplier;
        }
        supplier.reset(x, y, z);
        this.biome = supplier;
        this.blockY = y;
        this.waterHeight = waterHeight;
        this.stoneDepthBelow = stoneDepthBelow;
        this.stoneDepthAbove = stoneDepthAbove;
        ci.cancel();
    }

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
        this.updateY(stoneDepthAbove, stoneDepthBelow, waterHeight, x, y, z);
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
