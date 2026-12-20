package org.admany.lc2h.compat.preview;

import java.util.Map;

@FunctionalInterface
public interface StructurePreviewProvider {
    Map<Long, PreviewColumn> build(Request request);

    record Request(long seed, String dimension, int minX, int minZ, int maxX, int maxZ, long deadlineNanos) {
        public boolean expired() { return Thread.currentThread().isInterrupted() || System.nanoTime() >= deadlineNanos; }
    }
}
