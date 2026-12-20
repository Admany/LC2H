package org.admany.lc2h.worldgen.terrain;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class CityBlendTargetTest {
    @Test
    void nestedChunkTargetsDoNotReplaceTheOuterOwner() {
        assertNull(CityBlendTarget.current());
        CityBlendTarget.with(-14, 5, () -> {
            assertEquals(new CityBlendTarget.Target(-14, 5), CityBlendTarget.current());
            assertEquals(new CityBlendTarget.Target(100, 200),
                CityBlendTarget.with(100, 200, CityBlendTarget::current));
            assertEquals(new CityBlendTarget.Target(-14, 5), CityBlendTarget.current());
            return null;
        });
        assertNull(CityBlendTarget.current());
    }

    @Test
    void failingChunkDoesNotLeakItsOwnerToTheNextChunk() {
        assertThrows(IllegalStateException.class, () -> CityBlendTarget.with(1, 2, () -> {
            throw new IllegalStateException("test");
        }));
        assertNull(CityBlendTarget.current());
    }
}
