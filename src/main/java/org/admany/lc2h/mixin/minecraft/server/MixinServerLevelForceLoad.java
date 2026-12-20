package org.admany.lc2h.mixin.minecraft.server;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.LevelChunk;
import org.admany.lc2h.worldgen.async.ForceLoadContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(ServerLevel.class)
public class MixinServerLevelForceLoad {
    @Redirect(method = "setChunkForced", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/server/level/ServerLevel;getChunk(II)Lnet/minecraft/world/level/chunk/LevelChunk;"))
    private LevelChunk lc2h$keepCommandChunkLoadAsync(ServerLevel level, int chunkX, int chunkZ) {
        if (ForceLoadContext.matches(level, chunkX, chunkZ)) {
            return level.getChunkSource().getChunkNow(chunkX, chunkZ);
        }
        return level.getChunk(chunkX, chunkZ);
    }
}
