package org.admany.lc2h.mixin.lostcities.terrain;

import com.google.common.collect.MapMaker;
import mcjty.lostcities.setup.Config;
import mcjty.lostcities.worldgen.GlobalTodo;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import org.admany.lc2h.worldgen.lostcities.Lc2hTodoQueue;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.Consumer;

@Mixin(value = GlobalTodo.class, remap = false)
public abstract class MixinGlobalTodoReadyGate {
    @Unique
    private static final ConcurrentMap<Level, GlobalTodo> LC2H$INSTANCES = new MapMaker().weakKeys().makeMap();
    @Unique
    private static final int LC2H$MIN_CHECKS = Math.max(8, Integer.getInteger("lc2h.todo.minChecks", 64));
    @Unique
    private static final long LC2H$ABSENT_GRACE = Math.max(20L, Long.getLong("lc2h.todo.absentGraceTicks", 200L));
    @Unique
    private static final long LC2H$WAIT_GRACE = Math.max(200L, Long.getLong("lc2h.todo.waitGraceTicks", 6000L));
    @Unique
    private static final boolean LC2H$STATS = Boolean.getBoolean("lc2h.todo.stats");
    @Unique
    private static final long LC2H$STATS_EVERY = Math.max(1L, Long.getLong("lc2h.todo.statsEvery", 600L));

    @Shadow @Final private Map<ChunkPos, Object> todoQueues;

    @Unique
    private final ConcurrentHashMap<ChunkPos, Long> lc2h$absentSince = new ConcurrentHashMap<>();
    @Unique
    private final ConcurrentHashMap<ChunkPos, Long> lc2h$waitingSince = new ConcurrentHashMap<>();
    @Unique
    private Iterator<Map.Entry<ChunkPos, Object>> lc2h$cursor;
    @Unique
    private long lc2h$ran;
    @Unique
    private long lc2h$expiredAbsent;
    @Unique
    private long lc2h$expiredWaiting;
    @Unique
    private long lc2h$calls;
    @Unique
    private long lc2h$added;

    @Overwrite
    public static GlobalTodo get(Level world) {
        return LC2H$INSTANCES.computeIfAbsent(world, key -> new GlobalTodo());
    }

    @Inject(method = "addTodo", at = @At("HEAD"))
    private void lc2h$resetClocks(BlockPos pos, Consumer<ServerLevel> code, CallbackInfo ci) {
        lc2h$added++;
        if (!lc2h$absentSince.isEmpty() || !lc2h$waitingSince.isEmpty()) {
            ChunkPos chunk = new ChunkPos(pos);
            lc2h$absentSince.remove(chunk);
            lc2h$waitingSince.remove(chunk);
        }
    }

    @Overwrite
    public void executeAndClearTodo(ServerLevel level) {
        Map<ChunkPos, Object> queues = this.todoQueues;
        if (LC2H$STATS && (++lc2h$calls % LC2H$STATS_EVERY) == 0L) {
            org.admany.lc2h.LC2H.LOGGER.warn(
                "[LC2H] TODO_STATS added={} pending={} ran={} expiredAbsent={} expiredWaiting={} absent={} waiting={}",
                lc2h$added, queues.size(), lc2h$ran, lc2h$expiredAbsent, lc2h$expiredWaiting, lc2h$absentSince.size(), lc2h$waitingSince.size());
        }
        if (queues.isEmpty()) {
            if (!lc2h$absentSince.isEmpty()) {
                lc2h$absentSince.clear();
            }
            if (!lc2h$waitingSince.isEmpty()) {
                lc2h$waitingSince.clear();
            }
            return;
        }
        Iterator<Map.Entry<ChunkPos, Object>> cursor = lc2h$cursor;
        if (cursor == null || !cursor.hasNext()) {
            java.util.List<Map.Entry<ChunkPos, Object>> snapshot;
            try {
                snapshot = new java.util.ArrayList<>(queues.size());
                for (Map.Entry<ChunkPos, Object> live : queues.entrySet()) {
                    snapshot.add(Map.entry(live.getKey(), live.getValue()));
                }
            } catch (java.util.ConcurrentModificationException retryNextTick) {
                lc2h$cursor = null;
                return;
            }
            cursor = snapshot.iterator();
            lc2h$cursor = cursor;
        }
        ServerChunkCache chunks = level.getChunkSource();
        long now = level.getGameTime();
        int remaining = Config.TODO_QUEUE_SIZE.get();
        int checks = Math.max(LC2H$MIN_CHECKS, remaining);
        while (remaining > 0 && checks-- > 0 && cursor.hasNext()) {
            Map.Entry<ChunkPos, Object> entry = cursor.next();
            ChunkPos pos = entry.getKey();
            if (chunks.getChunkNow(pos.x, pos.z) == null) {
                lc2h$expire(queues, lc2h$absentSince, pos, now, LC2H$ABSENT_GRACE, true);
                continue;
            }
            lc2h$absentSince.remove(pos);
            if (!lc2h$ready(chunks, pos)) {
                lc2h$expire(queues, lc2h$waitingSince, pos, now, LC2H$WAIT_GRACE, false);
                continue;
            }
            lc2h$waitingSince.remove(pos);
            Lc2hTodoQueue queue = (Lc2hTodoQueue) entry.getValue();
            try {
                int ran = queue.lc2h$run(remaining, level);
                remaining -= ran;
                lc2h$ran += ran;
            } catch (RuntimeException failure) {
                org.admany.lc2h.LC2H.LOGGER.warn("[LC2H] Lost Cities todo task failed at {}", pos, failure);
            }
            if (queue.lc2h$isEmpty()) {
                queues.computeIfPresent(pos, (key, current) -> ((Lc2hTodoQueue) current).lc2h$isEmpty() ? null : current);
            }
        }
   }

    @Unique
    private void lc2h$expire(Map<ChunkPos, Object> queues, ConcurrentHashMap<ChunkPos, Long> clock, ChunkPos pos, long now, long grace, boolean absent) {
        long since = clock.computeIfAbsent(pos, key -> now);
        if (now - since >= grace) {
            clock.remove(pos);
            if (queues.remove(pos) != null) {
                if (absent) {
                    lc2h$expiredAbsent++;
                } else {
                    lc2h$expiredWaiting++;
                }
            }
        }
    }

    @Unique
    private static boolean lc2h$ready(ServerChunkCache chunks, ChunkPos pos) {
        for (int x = pos.x - 1; x <= pos.x + 1; x++) {
            for (int z = pos.z - 1; z <= pos.z + 1; z++) {
                if ((x != pos.x || z != pos.z) && chunks.getChunkNow(x, z) == null) {
                    return false;
                }
            }
        }
        return true;
    }
}
