package org.admany.lc2h.worldgen.terrain;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CityShiftFieldReadinessTest {
    @Test
    void clearCancelsPendingNoiseDependencies() {
        var wait = CityShiftField.newReadinessWait(CityShiftField.readinessLifecycle());
        assertFalse(wait.isDone());
        CityShiftField.clear();
        assertTrue(wait.isCancelled());
    }

    @Test
    void oldWorldCannotRegisterAnotherPendingDependency() {
        long oldLifecycle = CityShiftField.readinessLifecycle();
        CityShiftField.clear();
        assertTrue(CityShiftField.newReadinessWait(oldLifecycle).isCancelled());
        var current = CityShiftField.newReadinessWait(CityShiftField.readinessLifecycle());
        assertFalse(current.isDone());
        current.cancel(false);
    }
}
