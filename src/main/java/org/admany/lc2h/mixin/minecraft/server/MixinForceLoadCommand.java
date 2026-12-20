package org.admany.lc2h.mixin.minecraft.server;

import net.minecraft.server.commands.ForceLoadCommand;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.ChunkStatus;
import org.admany.lc2h.mixin.accessor.minecraft.ServerChunkCacheInvoker;
import org.admany.lc2h.worldgen.async.ForceLoadContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(ForceLoadCommand.class)
public class MixinForceLoadCommand {
    @Redirect(method = "changeForceLoad", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/server/level/ServerLevel;setChunkForced(IIZ)Z"))
    private static boolean lc2h$addTicketWithoutWaiting(ServerLevel level, int chunkX, int chunkZ, boolean add) {
        if (!add) return level.setChunkForced(chunkX, chunkZ, false);
        boolean changed = ForceLoadContext.run(level, chunkX, chunkZ,
            () -> level.setChunkForced(chunkX, chunkZ, true));
        if (changed) {
            ((ServerChunkCacheInvoker) (Object) level.getChunkSource())
                .lc2h$getChunkFutureMainThread(chunkX, chunkZ, ChunkStatus.FULL, true);
        }
        return changed;
    }
}
