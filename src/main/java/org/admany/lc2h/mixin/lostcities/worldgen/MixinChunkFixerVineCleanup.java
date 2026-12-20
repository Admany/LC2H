package org.admany.lc2h.mixin.lostcities.worldgen;

import mcjty.lostcities.varia.ChunkCoord;
import mcjty.lostcities.worldgen.ChunkFixer;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@SuppressWarnings("target")
@Mixin(value = ChunkFixer.class, remap = false)
public final class MixinChunkFixerVineCleanup {
    @Redirect(
        method = "generateVines",
        at = @At(
            value = "INVOKE",
            target = "Lmcjty/lostcities/worldgen/ChunkFixer;removeUnsupportedVines(Lnet/minecraft/world/level/LevelAccessor;Lnet/minecraft/world/level/block/Block;IIIIII)V"
        ),
        require = 0,
        expect = 0,
        remap = false
    )
    private static void lc2h$skipSynchronousVineSweep(LevelAccessor world, Block vineBlock,
                                                       int minX, int minZ, int maxX, int maxZ,
                                                       int bottom, int top) {
    }

    @Redirect(
        method = "fix",
        at = @At(
            value = "INVOKE",
            target = "Lmcjty/lostcities/worldgen/ChunkFixer;removeUnsupportedBoundaryVines(Lmcjty/lostcities/varia/ChunkCoord;Lnet/minecraft/world/level/LevelAccessor;)V"
        ),
        require = 0,
        expect = 0,
        remap = false
    )
    private static void lc2h$skipSynchronousBoundaryVineSweep(ChunkCoord coord, LevelAccessor world) {
    }
}
