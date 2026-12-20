package org.admany.lc2h.worldgen.lostcities;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CompactBlocksTest {
    @Test
    void roundTripsPositions() {
        long[] positions = {
            new BlockPos(-30000000, -64, 29999999).asLong(),
            new BlockPos(5, 320, -7).asLong(),
            new BlockPos(0, 0, 0).asLong(),
            0L
        };
        CompactBlocks compact = CompactBlocks.of(positions, new BlockState[4], 3);

        assertEquals(3, compact.size());
        assertEquals(new BlockPos(-30000000, -64, 29999999), compact.get(0).pos());
        assertEquals(new BlockPos(5, 320, -7), compact.get(1).pos());
        assertEquals(new BlockPos(0, 0, 0), compact.get(2).pos());
        assertEquals(positions[1], compact.positionAt(1));
    }

    @Test
    void isImmutableAndCopyIsIdempotent() {
        CompactBlocks compact = CompactBlocks.of(new long[] {1L}, new BlockState[1], 1);

        assertThrows(UnsupportedOperationException.class, () -> compact.add(null));
        assertSame(compact, CompactBlocks.copyOf(compact));
        assertTrue(CompactBlocks.copyOf(List.of()).isEmpty());
        assertTrue(CompactBlocks.copyOf(null).isEmpty());
    }

    @Test
    void trimsCaptureArraysAndChecksBounds() {
        long[] positions = new long[16];
        BlockState[] states = new BlockState[16];
        positions[0] = new BlockPos(9, 9, 9).asLong();
        CompactBlocks compact = CompactBlocks.of(positions, states, 1);

        assertEquals(1, compact.size());
        assertEquals(new BlockPos(9, 9, 9), compact.get(0).pos());
        assertEquals(new BlockPos(9, 9, 9).asLong(), compact.positionAt(0));
        assertThrows(IndexOutOfBoundsException.class, () -> compact.get(1));
        assertTrue(CompactBlocks.of(positions, states, 0).isEmpty());
    }

    @Test
    void packedChunkCoordinatesMatchBlockPositions() {
        Set<Long> expected = new TreeSet<>();
        Set<Long> actual = new TreeSet<>();
        for (int x = -40; x < 40; x += 3) {
            for (int z = -40; z < 40; z += 5) {
                long packed = new BlockPos(x, 70, z).asLong();
                expected.add(ChunkPos.asLong(x >> 4, z >> 4));
                actual.add(ChunkPos.asLong(BlockPos.getX(packed) >> 4, BlockPos.getZ(packed) >> 4));
            }
        }
        assertTrue(expected.size() > 4);
        assertEquals(expected, actual);
    }
}
