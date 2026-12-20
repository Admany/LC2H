package org.admany.lc2h.neoforge.dev.debug.chunk;

public final class ChunkDebugOverlay {
    private static volatile ChunkDebugSelection SELECTION = new ChunkDebugSelection(false, null, null, null, null, null);

    private ChunkDebugOverlay() {
    }

    public static void applyServerUpdate(ChunkDebugSelection selection) {
        SELECTION = selection == null ? new ChunkDebugSelection(false, null, null, null, null, null) : selection;
    }
}