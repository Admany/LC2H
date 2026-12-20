package org.admany.lc2h.compat.seedgen;

import java.lang.reflect.Proxy;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SeedSyntheticWorldTest {
    @Test void recognizesOnlySeedGenStandIns() {
        assertTrue(SeedGenerationCompat.isSyntheticWorld(proxy(new mobius.seedrenderer.dh.TreeGrower.StandIn())));
        assertTrue(SeedGenerationCompat.isSyntheticWorld(proxy(new mobius.voxyseedgen.terrain.TreeGrower.StandIn())));
        assertFalse(SeedGenerationCompat.isSyntheticWorld(proxy((p, m, a) -> null)));
        assertFalse(SeedGenerationCompat.isSyntheticWorld(new Object()));
        assertFalse(SeedGenerationCompat.isSyntheticWorld(null));
    }

    private Object proxy(java.lang.reflect.InvocationHandler handler) {
        return Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{Runnable.class}, handler);
    }
}
