package org.admany.lc2h.mixin.minecraft.worldgen;

import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import org.admany.lc2h.worldgen.cleanup.VineClusterCleaner;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ChunkGenerator.class)
public abstract class MixinChunkGeneratorVineCleanup {
    @Inject(
        method = "applyBiomeDecoration(Lnet/minecraft/world/level/WorldGenLevel;Lnet/minecraft/world/level/chunk/ChunkAccess;Lnet/minecraft/world/level/StructureManager;)V",
        at = @At("RETURN")
    )
    private void lc2h$cleanDecoratedVines(WorldGenLevel level,
                                          ChunkAccess chunk,
                                          StructureManager structureManager,
                                          CallbackInfo ci) {
        if (level instanceof WorldGenRegion region) {
            VineClusterCleaner.cleanDecoratedChunk(region, chunk);
        }
    }
}
