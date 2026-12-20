package org.admany.lc2h.compat.seedgen;

import java.lang.ref.WeakReference;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.server.level.ServerLevel;

public final class VoxyPreviewRefresh {
    private static final Map<VoxyTileRevisions, WeakReference<ServerLevel>> FILLS = new WeakHashMap<>();

    private VoxyPreviewRefresh() { }

    public static synchronized void bind(VoxyTileRevisions tiles, Object terrain) {
        if (terrain instanceof SeedBound bound && bound.lc2h$seedContext() != null) {
            ServerLevel level = bound.lc2h$seedContext().level();
            if (level != null) FILLS.put(tiles, new WeakReference<>(level));
        }
    }

    public static synchronized void cityPlanChanged(ServerLevel level, int chunkX, int chunkZ) {
        FILLS.forEach((tiles, owner) -> {
            if (owner.get() == level) tiles.changed(chunkX, chunkZ);
        });
    }

    public static synchronized void clear() { FILLS.clear(); }
}
