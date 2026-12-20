package org.admany.lc2h.worldgen.lostcities;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

import java.util.AbstractList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.RandomAccess;

public final class CompactBlocks extends AbstractList<DeferredTreeQueue.CapturedBlock> implements RandomAccess {
    private static final CompactBlocks EMPTY = new CompactBlocks(new long[0], new BlockState[0], 0);

    private final long[] positions;
    private final BlockState[] states;
    private final int size;

    private CompactBlocks(long[] positions, BlockState[] states, int size) {
        this.positions = positions;
        this.states = states;
        this.size = size;
    }

    public static CompactBlocks empty() {
        return EMPTY;
    }

    public static CompactBlocks of(long[] positions, BlockState[] states, int size) {
        if (size <= 0) {
            return EMPTY;
        }
        return new CompactBlocks(Arrays.copyOf(positions, size), Arrays.copyOf(states, size), size);
    }

    public static List<DeferredTreeQueue.CapturedBlock> copyOf(Collection<DeferredTreeQueue.CapturedBlock> blocks) {
        if (blocks == null || blocks.isEmpty()) {
            return EMPTY;
        }
        if (blocks instanceof CompactBlocks compact) {
            return compact;
        }
        long[] positions = new long[blocks.size()];
        BlockState[] states = new BlockState[positions.length];
        int count = 0;
        for (DeferredTreeQueue.CapturedBlock block : blocks) {
            if (block == null || block.pos() == null || block.state() == null) {
                throw new NullPointerException("captured block");
            }
            positions[count] = block.pos().asLong();
            states[count] = block.state();
            count++;
        }
        return new CompactBlocks(positions, states, count);
    }

    public long positionAt(int index) {
        return positions[index];
    }

    @Override
    public DeferredTreeQueue.CapturedBlock get(int index) {
        if (index < 0 || index >= size) {
            throw new IndexOutOfBoundsException(index);
        }
        return new DeferredTreeQueue.CapturedBlock(BlockPos.of(positions[index]), states[index]);
    }

    @Override
    public int size() {
        return size;
    }
}
