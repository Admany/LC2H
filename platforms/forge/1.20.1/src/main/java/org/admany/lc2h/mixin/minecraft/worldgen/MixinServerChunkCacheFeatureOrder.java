package org.admany.lc2h.mixin.minecraft.worldgen;

import com.mojang.datafixers.util.Either;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkStatus;
import org.admany.lc2h.worldgen.sched.FeatureOrder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.concurrent.CompletableFuture;

@Mixin(ServerChunkCache.class)
public abstract class MixinServerChunkCacheFeatureOrder {
    @Inject(method = "getChunkFutureMainThread", at = @At("HEAD"))
    private void lc2h$featureOrderTicket(int chunkX, int chunkZ, ChunkStatus status, boolean load,
                                         CallbackInfoReturnable<CompletableFuture<Either<ChunkAccess, ChunkHolder.ChunkLoadingFailure>>> cir) {
        if (load) {
            FeatureOrder.onMainThreadRequest((ServerChunkCache) (Object) this, chunkX, chunkZ, status);
        }
    }
}
