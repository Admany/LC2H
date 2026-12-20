package org.admany.lc2hparity.neoforge;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import org.admany.lc2hparity.ParityDriverCore;

@Mod("lc2hparity")
public final class ParityDriverNeoForge implements ParityDriverCore.Compat {
    public ParityDriverNeoForge() {
        NeoForge.EVENT_BUS.addListener((ServerStartedEvent event) -> ParityDriverCore.onServerStarted(event.getServer(), this));
        if (Boolean.getBoolean("lc2hparity.ui")) {
            NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.client.event.ClientTickEvent.Post event) -> org.admany.lc2hparity.ClientUiProbe.tick());
        }
    }

    @Override
    public void generate(ServerLevel level, int chunkX, int chunkZ, boolean fullStatus) {
        level.getChunk(chunkX, chunkZ, fullStatus ? ChunkStatus.FULL : ChunkStatus.FEATURES, true);
    }

    @Override
    public double averageTickMs(MinecraftServer server) {
        return server.getAverageTickTimeNanos() / 1_000_000.0;
    }

    @Override
    public String version() {
        return "neoforge-1.21.1";
    }
}
