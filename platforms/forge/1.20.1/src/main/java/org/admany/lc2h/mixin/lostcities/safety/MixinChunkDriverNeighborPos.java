package org.admany.lc2h.mixin.lostcities.safety;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(targets = "mcjty.lostcities.worldgen.ChunkDriver", remap = false)
abstract class MixinChunkDriverNeighborPos {
    @Unique
    private final BlockPos.MutableBlockPos lc2h$neighbor = new BlockPos.MutableBlockPos();

    @Redirect(
        method = "updateAdjacent",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/core/BlockPos;m_121945_(Lnet/minecraft/core/Direction;)Lnet/minecraft/core/BlockPos;", remap = false),
        remap = false
    )
    private BlockPos lc2h$neighborPos(BlockPos from, Direction direction) {
        return lc2h$neighbor.setWithOffset(from, direction);
    }
}
