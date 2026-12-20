package org.admany.lc2h.bootstrap;

import net.minecraftforge.event.level.ChunkEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import org.admany.lc2h.LC2H;
import org.admany.lc2h.util.runtime.Lc2hRuntimeModes;

public class WorldGenHandler {
    private static final boolean TRACE_CHUNK_LOADS = Boolean.getBoolean("lc2h.trace.chunk_loads");

    @SubscribeEvent
    public void onChunkLoad(ChunkEvent.Load event) {
        if (Lc2hRuntimeModes.isolatedWorldParityBaseline()) {
            return;
        }
        if (TRACE_CHUNK_LOADS) {
            LC2H.LOGGER.debug("Chunk loaded at {} - checking for async tasks", event.getChunk().getPos());
        }
    }
}
