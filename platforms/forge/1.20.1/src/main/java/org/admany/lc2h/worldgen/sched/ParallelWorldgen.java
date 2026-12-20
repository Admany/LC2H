package org.admany.lc2h.worldgen.sched;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkStatus;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

public final class ParallelWorldgen {
    private ParallelWorldgen() {
    }

    private enum Mode { SERIAL, PARALLEL, LOCKED_3X3, ORDERED }

    private static final boolean PARALLEL_STEPS = FeatureOrder.ON
        ? !"false".equalsIgnoreCase(System.getProperty("lc2h.parallelWorldgen", "true"))
        : Boolean.getBoolean("lc2h.parallelWorldgen");

    private static final int THREADS = Math.max(2, Integer.getInteger("lc2h.parallelWorldgen.threads",
        org.admany.lc2h.concurrency.CpuBudget.WORKERS - 1));

    private static final ThreadPoolExecutor POOL;

    static {
        AtomicInteger id = new AtomicInteger();
        POOL = new ThreadPoolExecutor(THREADS, THREADS, 30, TimeUnit.SECONDS, new LinkedBlockingQueue<>(), r -> {
            Thread t = new Thread(r, "LC2H-gen-" + id.incrementAndGet());
            t.setDaemon(true);

            t.setPriority(Thread.NORM_PRIORITY - 1);
            return t;
        });
        POOL.allowCoreThreadTimeOut(true);
    }

    private static final Object LOCK = new Object();
    private static final Set<Long> HELD = new HashSet<>();
    private static final LinkedList<Pending> WAITING = new LinkedList<>();

    private record Pending(int x, int z, Runnable task) {
    }

    private static Mode mode(ChunkStatus status) {
        if (status == ChunkStatus.FEATURES && FeatureOrder.ON) {
            return Mode.ORDERED;
        }
        if (!PARALLEL_STEPS) {
            return Mode.SERIAL;
        }
        if (status == ChunkStatus.SURFACE || status == ChunkStatus.CARVERS) {
            return Mode.PARALLEL;
        }
        if (status == ChunkStatus.FEATURES) {
            return Mode.LOCKED_3X3;
        }
        return Mode.SERIAL;
    }

    public static Executor wrap(Executor mailbox, ChunkPos pos, ChunkStatus status, ServerLevel level,
                                java.util.function.LongPredicate eligible) {
        Mode mode = mode(status);
        if (mode == Mode.SERIAL || pos == null) {
            return mailbox;
        }
        int x = pos.x;
        int z = pos.z;
        if (mode == Mode.PARALLEL) {
            return task -> mailbox.execute(() -> POOL.execute(task));
        }
        if (mode == Mode.ORDERED) {
            if (level == null) {
                return mailbox;
            }
            if (PARALLEL_STEPS) {
                Executor locked = run -> runLocked(new Pending(x, z, run));
                return task -> mailbox.execute(() -> FeatureOrder.submit(level, eligible, x, z, task, locked, false));
            }
            return task -> mailbox.execute(() -> FeatureOrder.submit(level, eligible, x, z, task, mailbox, true));
        }
        return task -> mailbox.execute(() -> runLocked(new Pending(x, z, task)));
    }

    private static void runLocked(Pending pending) {
        synchronized (LOCK) {
            if (!tryTake(pending.x, pending.z)) {
                WAITING.add(pending);
                return;
            }
        }
        POOL.execute(() -> runAndRelease(pending));
    }

    private static void runAndRelease(Pending pending) {
        try {
            pending.task.run();
        } finally {
            List<Pending> ready = new ArrayList<>();
            synchronized (LOCK) {
                release(pending.x, pending.z);
                Iterator<Pending> it = WAITING.iterator();
                while (it.hasNext()) {
                    Pending next = it.next();
                    if (tryTake(next.x, next.z)) {
                        it.remove();
                        ready.add(next);
                    }
                }
            }
            for (Pending next : ready) {
                POOL.execute(() -> runAndRelease(next));
            }
        }
    }

    private static boolean tryTake(int cx, int cz) {
        for (int dz = -1; dz <= 1; dz++) {
            for (int dx = -1; dx <= 1; dx++) {
                if (HELD.contains(ChunkPos.asLong(cx + dx, cz + dz))) {
                    return false;
                }
            }
        }
        for (int dz = -1; dz <= 1; dz++) {
            for (int dx = -1; dx <= 1; dx++) {
                HELD.add(ChunkPos.asLong(cx + dx, cz + dz));
            }
        }
        return true;
    }

    private static void release(int cx, int cz) {
        for (int dz = -1; dz <= 1; dz++) {
            for (int dx = -1; dx <= 1; dx++) {
                HELD.remove(ChunkPos.asLong(cx + dx, cz + dz));
            }
        }
    }
}
