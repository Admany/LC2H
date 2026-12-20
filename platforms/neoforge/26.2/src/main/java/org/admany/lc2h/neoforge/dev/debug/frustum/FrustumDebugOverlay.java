package org.admany.lc2h.neoforge.dev.debug.frustum;

public final class FrustumDebugOverlay {
    private static volatile FrustumDebugState STATE = new FrustumDebugState(false, null);

    private FrustumDebugOverlay() {
    }

    public static void applyServerUpdate(FrustumDebugState state) {
        STATE = state == null ? new FrustumDebugState(false, null) : state;
    }
}