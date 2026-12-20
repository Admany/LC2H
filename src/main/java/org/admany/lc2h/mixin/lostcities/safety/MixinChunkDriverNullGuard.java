package org.admany.lc2h.mixin.lostcities.safety;

import mcjty.lostcities.worldgen.ChunkDriver;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import org.admany.lc2h.worldgen.lostcities.ChunkDriverBlockEntityCleanup;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = ChunkDriver.class, remap = false)
public class MixinChunkDriverNullGuard {
    @Inject(method = "correct", at = @At("HEAD"), cancellable = true)
    private void lc2h$nullGuard(BlockState state, CallbackInfoReturnable<BlockState> cir) {
        if (state == null) {
            cir.setReturnValue(null);
        }
    }

    @Inject(method = "actuallyGenerate", at = @At("RETURN"))
    private void lc2h$removeStalePendingBlockEntities(ChunkAccess chunk, CallbackInfo ci) {
        if (chunk == null) {
            return;
        }
        try {
            for (BlockPos pos : chunk.getBlockEntitiesPos()) {
                ChunkDriverBlockEntityCleanup.checked();
                if (!chunk.getBlockState(pos).hasBlockEntity()) {
                    chunk.removeBlockEntity(pos);
                    ChunkDriverBlockEntityCleanup.removed();
                }
            }
        } catch (Throwable ignored) {
            ChunkDriverBlockEntityCleanup.failed();
        }
    }
}
