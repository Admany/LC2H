package org.admany.lc2h.mixin.lostcities.terrain;

import mcjty.lostcities.varia.TodoQueue;
import net.minecraft.server.level.ServerLevel;
import org.admany.lc2h.worldgen.lostcities.Lc2hTodoQueue;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

import java.util.function.Consumer;

@Mixin(targets = "mcjty.lostcities.worldgen.GlobalTodo$TodoQueues", remap = false)
abstract class MixinGlobalTodoQueues implements Lc2hTodoQueue {
    @Shadow @Final private TodoQueue<Consumer<ServerLevel>> todo;

    @Override
    public int lc2h$run(int budget, ServerLevel level) {
        return todo.forEach(budget, (pos, code) -> code.accept(level));
    }

    @Override
    public boolean lc2h$isEmpty() {
        return todo.isEmpty();
    }
}
