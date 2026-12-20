package org.admany.lc2hparity.forge;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.fml.common.Mod;
import org.admany.lc2hparity.ParityDriverCore;

@Mod("lc2hparity")
public final class ParityDriverForge implements ParityDriverCore.Compat {
    public ParityDriverForge() {
        MinecraftForge.EVENT_BUS.addListener((ServerStartedEvent event) -> ParityDriverCore.onServerStarted(event.getServer(), this));
    }

    @Override
    public void generate(ServerLevel level, int chunkX, int chunkZ, boolean fullStatus) {
        level.getChunk(chunkX, chunkZ, fullStatus ? ChunkStatus.FULL : ChunkStatus.FEATURES, true);
    }

    @Override
    public double averageTickMs(MinecraftServer server) {
        return server.getAverageTickTime();
    }

    @Override
    public String version() {
        return "forge-1.20.1";
    }
}
