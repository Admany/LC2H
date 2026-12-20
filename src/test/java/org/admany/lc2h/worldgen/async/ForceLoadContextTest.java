package org.admany.lc2h.worldgen.async;

import org.junit.jupiter.api.Test;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;

class ForceLoadContextTest {
    @Test
    void directRequestsKeepNormalBehaviour() {
        assertFalse(ForceLoadContext.matches(new Object(), 48, 48));
    }

    @Test
    void onlyMatchesTheExactLevelAndChunk() {
        Object level = new Object();
        assertTrue(ForceLoadContext.run(level, -48, 49, () -> {
            assertTrue(ForceLoadContext.matches(level, -48, 49));
            assertFalse(ForceLoadContext.matches(level, -47, 49));
            assertFalse(ForceLoadContext.matches(level, -48, 50));
            assertFalse(ForceLoadContext.matches(new Object(), -48, 49));
            return true;
        }));
        assertFalse(ForceLoadContext.matches(level, -48, 49));
    }

    @Test
    void keepsTheNativeReturnValue() {
        assertFalse(ForceLoadContext.run(new Object(), 0, 0, () -> false));
    }

    @Test
    void exceptionsDoNotLeakIntoTheNextRequest() {
        Object level = new Object();
        assertThrows(IllegalStateException.class, () -> ForceLoadContext.run(level, 0, 0, () -> {
            throw new IllegalStateException();
        }));
        assertFalse(ForceLoadContext.matches(level, 0, 0));
    }

    @Test
    void restoresNestedRequestsEvenAfterFailure() {
        Object level = new Object();
        ForceLoadContext.run(level, 1, 2, () -> {
            assertThrows(IllegalStateException.class, () -> ForceLoadContext.run(level, 3, 4, () -> {
                assertTrue(ForceLoadContext.matches(level, 3, 4));
                assertFalse(ForceLoadContext.matches(level, 1, 2));
                throw new IllegalStateException();
            }));
            assertTrue(ForceLoadContext.matches(level, 1, 2));
            return true;
        });
        assertFalse(ForceLoadContext.matches(level, 1, 2));
    }

    @Test
    void scopeNeverLeaksToGenerationWorkers() throws Exception {
        Object level = new Object();
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            ForceLoadContext.run(level, 1, 2, () -> {
                try {
                    assertFalse(executor.submit(() -> ForceLoadContext.matches(level, 1, 2))
                        .get(5, TimeUnit.SECONDS));
                } catch (Exception failure) {
                    throw new AssertionError(failure);
                }
                return true;
            });
        } finally {
            executor.shutdownNow();
        }
    }
}
