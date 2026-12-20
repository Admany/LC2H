package org.admany.lc2h.worldgen.lostcities;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import mcjty.lostcities.setup.Registration;
import mcjty.lostcities.varia.ChunkCoord;
import mcjty.lostcities.worldgen.lost.cityassets.AssetRegistries;
import mcjty.lostcities.worldgen.lost.cityassets.Building;
import mcjty.lostcities.worldgen.IDimensionInfo;
import mcjty.lostcities.worldgen.lost.BuildingInfo;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import org.admany.lc2h.LC2H;
import org.admany.lc2h.concurrency.CpuBudget;
import org.admany.lc2h.util.log.ChatMessenger;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.atomic.AtomicBoolean;

public final class LocateSearch {
    private static final int MAX_RADIUS = Math.max(8, Integer.getInteger("lc2h.locate.maxRadius", 192));
    private static final long MAX_MILLIS = Math.max(5_000L, Long.getLong("lc2h.locate.maxSeconds", 120L) * 1000L);
    private static final int MAX_RESULTS = 5;
    private static final int PROGRESS_EVERY = 24;
    private static final Set<UUID> ACTIVE = ConcurrentHashMap.newKeySet();
    private static final AtomicBoolean LOGGED_FAILURE = new AtomicBoolean(false);
    private static volatile ForkJoinPool pool;

    private LocateSearch() {
    }

    private static ForkJoinPool pool() {
        ForkJoinPool current = pool;
        if (current == null) {
            synchronized (LocateSearch.class) {
                current = pool;
                if (current == null) {
                    int threads = Math.max(2, Math.min(8, CpuBudget.WORKERS / 2));
                    current = new ForkJoinPool(threads, task -> {
                        java.util.concurrent.ForkJoinWorkerThread thread =
                            ForkJoinPool.defaultForkJoinWorkerThreadFactory.newThread(task);
                        thread.setName("lc2h-locate-" + thread.getPoolIndex());
                        thread.setDaemon(true);
                        thread.setPriority(Thread.NORM_PRIORITY - 1);
                        return thread;
                    }, null, false);
                    pool = current;
                }
            }
        }
        return current;
    }

    public static int start(CommandSourceStack source, ResourceLocation target) throws CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        ServerLevel level = (ServerLevel) player.level();
        IDimensionInfo provider = Registration.LOSTCITY_FEATURE.get().getDimensionInfo(level);
        if (provider == null) {
            ChatMessenger.error(source, "This dimension doesn't support Lost Cities!");
            return 0;
        }
        ResourceLocation resolved = resolve(target);
        if (resolved == null) {
            ChatMessenger.error(source, "Unknown Lost Cities building '" + target + "'. Use the full id, for example lostcities:building1 (tab-complete lists them).");
            return 0;
        }
        final ResourceLocation searchTarget = resolved;
        UUID owner = player.getUUID();
        if (!ACTIVE.add(owner)) {
            ChatMessenger.warn(source, "A locate search is already running for you.");
            return 0;
        }
        int originX = player.blockPosition().getX() >> 4;
        int originZ = player.blockPosition().getZ() >> 4;
        net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> dimension = level.dimension();
        ChatMessenger.info(source, "Searching for " + searchTarget + " up to " + (MAX_RADIUS * 16) + " blocks away...");
        pool().execute(() -> {
            try {
                run(source, searchTarget, provider, dimension, originX, originZ);
            } catch (Throwable t) {
                LC2H.LOGGER.warn("[LC2H] locate search failed: {}", t.toString());
                reply(source, false, "Locate search failed: " + t.getClass().getSimpleName());
            } finally {
                ACTIVE.remove(owner);
            }
        });
        return 1;
    }

    private static ResourceLocation resolve(ResourceLocation target) {
        try {
            ResourceLocation byPath = null;
            boolean bare = "minecraft".equals(target.getNamespace());
            for (Building building : AssetRegistries.BUILDINGS.getIterable()) {
                ResourceLocation id = building.getId();
                if (id.equals(target)) {
                    return id;
                }
                if (bare && byPath == null && id.getPath().equals(target.getPath())) {
                    byPath = id;
                }
            }
            return byPath;
        } catch (Throwable t) {
            LC2H.LOGGER.debug("[LC2H] locate id resolve failed: {}", t.toString());
            return target;
        }
    }

    private static void run(CommandSourceStack source,
                            ResourceLocation target,
                            IDimensionInfo provider,
                            net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> dimension,
                            int originX,
                            int originZ) {
        long deadline = System.currentTimeMillis() + MAX_MILLIS;
        List<int[]> hits = new ArrayList<>();
        int hitRing = -1;
        int lastRing = 0;
        for (int ring = 0; ring <= MAX_RADIUS; ring++) {
            if (System.currentTimeMillis() > deadline) {
                break;
            }
            if (hitRing >= 0 && ring > Math.ceil(hitRing * 1.42D) + 1) {
                break;
            }
            lastRing = ring;
            List<int[]> found = scanRing(provider, dimension, target, originX, originZ, ring);
            if (!found.isEmpty()) {
                hits.addAll(found);
                if (hitRing < 0) {
                    hitRing = ring;
                }
                if (hits.size() >= MAX_RESULTS * 4) {
                    break;
                }
            }
            if (hitRing < 0 && ring > 0 && ring % PROGRESS_EVERY == 0) {
                String text = "Still searching... " + (ring * 16) + " blocks covered";
                reply(source, false, text);
            }
        }
        if (hits.isEmpty()) {
            boolean timedOut = System.currentTimeMillis() > deadline;
            reply(source, false, "No " + target + " found within " + (lastRing * 16) + " blocks"
                + (timedOut ? " (search time limit reached)." : "."));
            return;
        }
        hits.sort(Comparator.comparingLong(hit -> {
            long dx = hit[0] - originX;
            long dz = hit[1] - originZ;
            return dx * dx + dz * dz;
        }));
        int shown = Math.min(MAX_RESULTS, hits.size());
        reply(source, true, "Found " + target + " (" + shown + " nearest):");
        for (int i = 0; i < shown; i++) {
            int[] hit = hits.get(i);
            long dx = (long) (hit[0] - originX) * 16L;
            long dz = (long) (hit[1] - originZ) * 16L;
            long distance = Math.round(Math.sqrt((double) (dx * dx + dz * dz)));
            reply(source, true, String.format(Locale.ROOT, " - x=%d z=%d (chunk %d, %d), %d blocks away",
                hit[0] * 16 + 8, hit[1] * 16 + 8, hit[0], hit[1], distance));
        }
    }

    private static List<int[]> scanRing(IDimensionInfo provider,
                                        net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> dimension,
                                        ResourceLocation target,
                                        int originX,
                                        int originZ,
                                        int ring) {
        List<int[]> positions = new ArrayList<>(ring == 0 ? 1 : ring * 8);
        if (ring == 0) {
            positions.add(new int[] {originX, originZ});
        } else {
            for (int d = -ring; d <= ring; d++) {
                positions.add(new int[] {originX + d, originZ - ring});
                positions.add(new int[] {originX + d, originZ + ring});
            }
            for (int d = -ring + 1; d <= ring - 1; d++) {
                positions.add(new int[] {originX - ring, originZ + d});
                positions.add(new int[] {originX + ring, originZ + d});
            }
        }
        if (positions.size() < 24) {
            List<int[]> out = new ArrayList<>();
            for (int[] pos : positions) {
                if (matches(provider, dimension, target, pos[0], pos[1])) {
                    out.add(pos);
                }
            }
            return out;
        }
        return positions.parallelStream()
            .filter(pos -> matches(provider, dimension, target, pos[0], pos[1]))
            .collect(java.util.stream.Collectors.toList());
    }

    private static boolean matches(IDimensionInfo provider,
                                   net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> dimension,
                                   ResourceLocation target,
                                   int chunkX,
                                   int chunkZ) {
        try {
            ChunkCoord coord = new ChunkCoord(dimension, chunkX, chunkZ);
            if (!BuildingInfo.isCity(coord, provider)) {
                return false;
            }
            BuildingInfo info = BuildingInfo.getBuildingInfo(coord, provider);
            return info != null && info.hasBuilding && info.getBuilding() != null
                && target.equals(info.getBuilding().getId());
        } catch (Throwable t) {
            if (LOGGED_FAILURE.compareAndSet(false, true)) {
                LC2H.LOGGER.debug("[LC2H] locate probe failed at {},{}: {}", chunkX, chunkZ, t.toString());
            }
            return false;
        }
    }

    private static void reply(CommandSourceStack source, boolean success, String message) {
        try {
            source.getServer().execute(() -> {
                try {
                    if (success) {
                        ChatMessenger.success(source, message);
                    } else {
                        ChatMessenger.info(source, message);
                    }
                } catch (Throwable ignored) {
                }
            });
        } catch (Throwable ignored) {
        }
    }
}
