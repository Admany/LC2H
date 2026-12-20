package org.admany.lc2h.util;

import org.junit.jupiter.api.Test;
import java.util.ArrayList;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

class ClaimableFutureTest {
    @Test
    void onlyOneCallerOwnsTheWork() throws Exception {
        ClaimableFuture<Integer> future = new ClaimableFuture<>();
        AtomicInteger owners = new AtomicInteger();
        ExecutorService executor = Executors.newFixedThreadPool(8);
        try {
            CountDownLatch start = new CountDownLatch(1);
            var tasks = new ArrayList<Future<?>>();
            for (int i = 0; i < 32; i++) {
                tasks.add(executor.submit(() -> {
                    start.await();
                    if (future.tryClaim()) {
                        owners.incrementAndGet();
                        future.complete(71);
                    }
                    return null;
                }));
            }
            start.countDown();
            for (Future<?> task : tasks) task.get(5, TimeUnit.SECONDS);
            assertEquals(1, owners.get());
            assertEquals(71, future.get());
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void synchronousCallerCanTakeQueuedWorkWithoutRunningItTwice() {
        ClaimableFuture<Integer> future = new ClaimableFuture<>();
        AtomicInteger work = new AtomicInteger();
        Runnable queued = () -> {
            if (future.tryClaim()) future.complete(work.incrementAndGet());
        };
        assertTrue(future.tryClaim());
        future.complete(work.incrementAndGet());
        queued.run();
        assertEquals(1, work.get());
        assertEquals(1, future.join());
    }

    @Test
    void cancelledAndFinishedWorkCannotBeClaimed() {
        ClaimableFuture<Integer> cancelled = new ClaimableFuture<>();
        cancelled.cancel(false);
        assertFalse(cancelled.tryClaim());
        ClaimableFuture<Integer> complete = new ClaimableFuture<>();
        complete.complete(1);
        assertFalse(complete.tryClaim());
    }

    @Test
    void runningWorkCannotBeTakenOverOrForceAWait() {
        ClaimableFuture<Integer> future = new ClaimableFuture<>();
        assertTrue(future.tryClaim());
        assertFalse(future.tryClaim());
        assertNull(future.getNow(null));
        assertFalse(future.isDone());
        future.complete(71);
        assertEquals(71, future.getNow(null));
    }

    @Test
    void cancellationWinsOverLatePublication() {
        ClaimableFuture<Integer> future = new ClaimableFuture<>();
        assertTrue(future.tryClaim());
        assertTrue(future.cancel(false));
        assertFalse(future.complete(71));
        assertTrue(future.isCancelled());
    }

    @Test
    void failureStaysVisibleAndCannotBeReclaimed() {
        ClaimableFuture<Integer> future = new ClaimableFuture<>();
        assertTrue(future.tryClaim());
        future.completeExceptionally(new RejectedExecutionException());
        assertFalse(future.tryClaim());
        assertThrows(CompletionException.class, future::join);
    }
}
