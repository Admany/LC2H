package org.admany.lc2h.worldgen.cleanup;

import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.admany.lc2h.LC2H;
import org.admany.lc2h.util.chunk.ChunkPostProcessor;

import java.util.concurrent.atomic.AtomicBoolean;

@Mod.EventBusSubscriber(modid = LC2H.MODID)
public final class VineAudit {
    private static final AtomicBoolean STARTED = new AtomicBoolean(false);
    private static final AtomicBoolean FORCED = new AtomicBoolean(false);
    private static volatile Thread sampler;
    private static final java.util.List<BlockPos> PLANTED = new java.util.ArrayList<>();
    private static final java.util.List<BlockPos> CONTROLS = new java.util.ArrayList<>();
    private static final AtomicBoolean PLANTED_DONE = new AtomicBoolean(false);

    private static void plantSelfTest(ServerLevel level, int cx, int cz) {
        if (!PLANTED_DONE.compareAndSet(false, true)) {
            return;
        }
        LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
        if (chunk == null) {
            PLANTED_DONE.set(false);
            return;
        }
        Block[] floaters = {Blocks.TORCH, Blocks.OAK_SAPLING, Blocks.LANTERN, Blocks.RAIL, Blocks.REDSTONE_WIRE, Blocks.SUGAR_CANE,
            Blocks.OAK_PRESSURE_PLATE, Blocks.WHITE_CARPET, Blocks.BAMBOO, Blocks.DEAD_BUSH, Blocks.BROWN_MUSHROOM, Blocks.REPEATER,
            Blocks.SNOW, Blocks.CACTUS, Blocks.WHEAT, Blocks.POPPY, Blocks.FERN, Blocks.COMPARATOR, Blocks.POWERED_RAIL, Blocks.LEVER};
        int baseX = chunk.getPos().getMinBlockX();
        int baseZ = chunk.getPos().getMinBlockZ();
        int y = 240;
        for (int i = 0; i < floaters.length; i++) {
            BlockPos pos = new BlockPos(baseX + 2 + (i % 4) * 3, y + (i / 4) * 4, baseZ + 2 + ((i / 4) % 4) * 3);
            level.setBlock(pos, floaters[i].defaultBlockState(), 2 | 16 | 128);
            PLANTED.add(pos);
        }
        BlockPos base = new BlockPos(baseX + 12, y, baseZ + 12);
        level.setBlock(base, Blocks.STONE.defaultBlockState(), 2 | 16 | 128);
        level.setBlock(base.above(), Blocks.TORCH.defaultBlockState(), 2 | 16 | 128);
        level.setBlock(base.above(2).above(), Blocks.STONE.defaultBlockState(), 2 | 16 | 128);
        CONTROLS.add(base);
        CONTROLS.add(base.above());
        CONTROLS.add(base.above(3));
        ChunkPostProcessor.forceRescanChunk(level, chunk.getPos());
        LC2H.LOGGER.warn("[LC2H] SELFTEST planted={} controls={}", PLANTED.size(), CONTROLS.size());
    }

    private static void reportSelfTest(ServerLevel level) {
        if (PLANTED.isEmpty()) {
            return;
        }
        int remaining = 0;
        StringBuilder left = new StringBuilder();
        for (BlockPos pos : PLANTED) {
            BlockState s = level.getBlockState(pos);
            if (!s.isAir()) {
                remaining++;
                left.append(net.minecraftforge.registries.ForgeRegistries.BLOCKS.getKey(s.getBlock()).getPath()).append(',');
            }
        }
        int controlsKept = 0;
        for (BlockPos pos : CONTROLS) {
            if (!level.getBlockState(pos).isAir()) {
                controlsKept++;
            }
        }
        LC2H.LOGGER.warn("[LC2H] SELFTEST remaining={}/{} controlsKept={}/{}", remaining, PLANTED.size(), controlsKept, CONTROLS.size());
    }

    private VineAudit() {
    }

    public static void start(MinecraftServer server) {
        if (Integer.getInteger("lc2hparity.radius", -1) < 0
            || "throughput".equals(System.getProperty("lc2hparity.mode"))
            || !STARTED.compareAndSet(false, true)) {
            return;
        }
        LC2H.LOGGER.warn("[LC2H] VINE_AUDIT sampler started");
        Thread thread = new Thread(() -> {
            try {
                while (!Thread.currentThread().isInterrupted()) {
                    Thread.sleep(4000L);
                    server.submit(() -> audit(server)).join();
                }
            } catch (InterruptedException ignored) {
            } catch (Throwable failure) {
                LC2H.LOGGER.warn("[LC2H] VINE_AUDIT sampler stopped", failure);
            }
        }, "lc2h-vine-audit");
        thread.setDaemon(true);
        sampler = thread;
        thread.start();
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        Thread thread = sampler;
        if (thread != null) {
            thread.interrupt();
        }
    }

    private static void audit(MinecraftServer server) {
        int radius = Integer.getInteger("lc2hparity.radius", -1);
        try {
            ServerLevel level = server.overworld();
            int centerX = Integer.getInteger("lc2hparity.centerX", 0);
            int centerZ = Integer.getInteger("lc2hparity.centerZ", 0);
            if (Boolean.getBoolean("lc2h.audit.force") && FORCED.compareAndSet(false, true)) {
                int window = Math.min(radius, 3);
                for (int cz = centerZ - window; cz <= centerZ + window; cz++) {
                    for (int cx = centerX - window; cx <= centerX + window; cx++) {
                        level.setChunkForced(cx, cz, true);
                    }
                }
            }
            if (Boolean.getBoolean("lc2h.audit.selftest")) {
                if (PLANTED_DONE.get()) {
                    reportSelfTest(level);
                } else {
                    plantSelfTest(level, centerX, centerZ);
                }
            }
            long chunks = 0L;
            long vines = 0L;
            long unsupported = 0L;
            long otherFamily = 0L;
            long decayLeaves = 0L;
            BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
            int minSection = SectionPos.blockToSectionCoord(level.getMinBuildHeight());
            for (int cz = centerZ - radius; cz <= centerZ + radius; cz++) {
                for (int cx = centerX - radius; cx <= centerX + radius; cx++) {
                    LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                    if (chunk == null) {
                        continue;
                    }
                    chunks++;
                    LevelChunkSection[] sections = chunk.getSections();
                    for (int i = 0; i < sections.length; i++) {
                        LevelChunkSection section = sections[i];
                        if (section == null || section.hasOnlyAir() || !section.getStates().maybeHas(s -> isFamily(s) || s.is(net.minecraft.tags.BlockTags.LEAVES))) {
                            continue;
                        }
                        int baseY = SectionPos.sectionToBlockCoord(minSection + i);
                        for (int y = 0; y < 16; y++) {
                            for (int z = 0; z < 16; z++) {
                                for (int x = 0; x < 16; x++) {
                                    BlockState state = section.getStates().get(x, y, z);
                                    if (state.is(net.minecraft.tags.BlockTags.LEAVES)) {
                                        if (state.hasProperty(net.minecraft.world.level.block.state.properties.BlockStateProperties.DISTANCE)
                                            && state.getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.DISTANCE) >= 7
                                            && !(state.hasProperty(net.minecraft.world.level.block.state.properties.BlockStateProperties.PERSISTENT)
                                            && state.getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.PERSISTENT))) {
                                            decayLeaves++;
                                        }
                                        continue;
                                    }
                                    if (!isFamily(state)) {
                                        continue;
                                    }
                                    cursor.set(chunk.getPos().getMinBlockX() + x, baseY + y, chunk.getPos().getMinBlockZ() + z);
                                    if (state.is(Blocks.VINE)) {
                                        vines++;
                                    } else {
                                        otherFamily++;
                                    }
                                    try {
                                        if (!state.canSurvive(level, cursor)) {
                                            unsupported++;
                                        }
                                    } catch (Throwable ignored) {
                                    }
                                }
                            }
                        }
                    }
                }
            }
            LC2H.LOGGER.warn("[LC2H] VINE_AUDIT chunks={} vines={} otherFamily={} decayLeaves={} canSurviveFalse={} | cleaner: {} | floatingQueue: {}",
                chunks, vines, otherFamily, decayLeaves, unsupported, VineClusterCleaner.diagnostics(), ChunkPostProcessor.floatingDiagnostics());
        } catch (Throwable t) {
            LC2H.LOGGER.warn("[LC2H] VINE_AUDIT failed", t);
        }
    }

    private static boolean isFamily(BlockState s) {
        return s.is(Blocks.VINE) || s.is(Blocks.CAVE_VINES) || s.is(Blocks.CAVE_VINES_PLANT)
            || s.is(Blocks.WEEPING_VINES) || s.is(Blocks.WEEPING_VINES_PLANT)
            || s.is(Blocks.TWISTING_VINES) || s.is(Blocks.TWISTING_VINES_PLANT)
            || s.is(Blocks.GLOW_LICHEN) || s.is(Blocks.HANGING_ROOTS);
    }
}

