package org.admany.lc2h.worldgen.lostcities;

import net.minecraft.server.level.ServerLevel;

public interface Lc2hTodoQueue {
    int lc2h$run(int budget, ServerLevel level);

    boolean lc2h$isEmpty();
}