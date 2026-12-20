package org.admany.lc2h.mixin.minecraft.worldgen;

import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.ChunkStatus;
import org.admany.lc2h.worldgen.sched.ParallelWorldgen;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

import java.util.concurrent.Executor;
import java.util.function.LongPredicate;

@Mixin(ChunkMap.class)
public abstract class MixinChunkMapParallelWorldgen {
    @Shadow @Final ServerLevel level;

    @Shadow protected abstract ChunkHolder getVisibleChunkIfPresent(long pos);

    @Unique
    private final LongPredicate lc2h$featureEligible = pos -> {
        ChunkHolder holder = getVisibleChunkIfPresent(pos);
        return holder != null && holder.getTicketLevel() <= 33 + ChunkStatus.getDistance(ChunkStatus.FEATURES);
    };

    @ModifyVariable(method = "scheduleChunkGeneration", at = @At("STORE"), ordinal = 0)
    private Executor lc2h$parallelWorldgenSteps(Executor mailbox, ChunkHolder holder, ChunkStatus status) {
        return ParallelWorldgen.wrap(mailbox, holder.getPos(), status, level, lc2h$featureEligible);
    }
}
