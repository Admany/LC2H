package org.admany.lc2h.worldgen.surface;

import net.minecraft.world.level.chunk.ChunkAccess;

public interface Lc2hSurfaceContext {
    void lc2h$updateXZ(int x, int z);

    void lc2h$updateY(int stoneDepthAbove, int stoneDepthBelow, int waterHeight, int x, int y, int z);

    int lc2h$minSurfaceLevel();

    ChunkAccess lc2h$chunk();
}
