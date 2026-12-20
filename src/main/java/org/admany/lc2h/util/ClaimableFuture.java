package org.admany.lc2h.util;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;

public final class ClaimableFuture<T> extends CompletableFuture<T> {
    private final AtomicBoolean claimed = new AtomicBoolean();

    public boolean tryClaim() {
        return !isDone() && claimed.compareAndSet(false, true);
    }
}
