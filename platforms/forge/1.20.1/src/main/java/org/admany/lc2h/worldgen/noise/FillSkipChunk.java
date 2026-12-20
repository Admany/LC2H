package org.admany.lc2h.worldgen.noise;

public interface FillSkipChunk {
    NoiseFillSkip.Plan lc2h$buildFillPlan();

    void lc2h$setFillPlan(NoiseFillSkip.Plan plan);

    int lc2h$cellWidth();

    int lc2h$cellHeight();

    void lc2h$setLazyColumn(boolean lazy);

    void lc2h$ensureColumnCorners(int lowestCorner);
}
