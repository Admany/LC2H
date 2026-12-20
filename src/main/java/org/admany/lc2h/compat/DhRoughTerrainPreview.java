package org.admany.lc2h.compat;

import mcjty.lostcities.config.LostCityProfile;
import mcjty.lostcities.worldgen.lost.CityRarityMap;
import net.minecraft.server.level.ServerLevel;
import org.admany.lc2h.config.ConfigManager;
import org.admany.lc2h.worldgen.lostcities.HighwayCityCenterIndex;
import org.admany.lc2h.worldgen.terrain.CityShiftField;
import org.admany.lc2h.worldgen.terrain.RoughTerrainBlend;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.LongAdder;

public final class DhRoughTerrainPreview {
    private static final boolean ENABLED = Boolean.parseBoolean(System.getProperty("lc2h.dh.roughBlend", "true"));
    private static final ConcurrentHashMap<ServerLevel, Preview> LEVELS = new ConcurrentHashMap<>();
    private static final LongAdder EXACT = new LongAdder();
    private static final LongAdder APPROXIMATE = new LongAdder();
    private static final LongAdder UNAVAILABLE = new LongAdder();
    private static final LongAdder FAILURES = new LongAdder();
    private static final ClassValue<Optional<MethodHandle>> UNWRAPPERS = new ClassValue<>() {
        @Override protected Optional<MethodHandle> computeValue(Class<?> type) {
            try {
                return Optional.of(MethodHandles.publicLookup().unreflect(type.getMethod("getWrappedMcObject")));
            } catch (ReflectiveOperationException | RuntimeException failure) {
                return Optional.empty();
            }
        }
    };

    private DhRoughTerrainPreview() { }

    public static void register(net.minecraft.server.MinecraftServer server) {
        if (!DHCompat.isLoaded() && !org.admany.lc2h.compat.seedgen.SeedGenerationCompat.present()) return;
        for (ServerLevel level : server.getAllLevels()) {
            try {
                org.admany.lc2h.compat.preview.DhStructurePreview.register(level);
                if (!ENABLED || !ConfigManager.CITY_BLEND_ENABLED) continue;
                mcjty.lostcities.worldgen.IDimensionInfo provider =
                    org.admany.lc2h.util.server.DimensionInfoAccessor.getForLevel(level);
                if (provider != null) CityShiftField.context(provider, provider.getProfile(),
                    org.admany.lc2h.worldgen.terrain.NaturalHeightSampler.forLevel(level));
            } catch (RuntimeException | LinkageError failure) {
                FAILURES.increment();
            }
        }
    }

    public static void register(CityShiftField.Context context) {
        if (!ENABLED || (!DHCompat.isLoaded() && !org.admany.lc2h.compat.seedgen.SeedGenerationCompat.present())
            || context == null || !context.settings().enabled()) return;
        ServerLevel level = context.terrain().level();
        if (level == null || !context.profile().isDefault()) return;
        Preview previous = LEVELS.get(level);
        if (previous != null && previous.context.provider() == context.provider()
            && previous.context.profile() == context.profile()
            && previous.context.settings().equals(context.settings())) return;
        LEVELS.put(level, new Preview(context, level.getSeed()));
    }

    public static int adjust(Object levelWrapper, int x, int z, int naturalHeight) {
        if (!ENABLED || !ConfigManager.CITY_BLEND_ENABLED || levelWrapper == null) return naturalHeight;
        try {
            Object unwrapped = levelWrapper;
            if (!(unwrapped instanceof ServerLevel)) {
                Optional<MethodHandle> unwrapper = UNWRAPPERS.get(levelWrapper.getClass());
                if (unwrapper.isEmpty()) return naturalHeight;
                unwrapped = unwrapper.get().invoke(levelWrapper);
            }
            if (!(unwrapped instanceof ServerLevel level)) return naturalHeight;
            Preview preview = LEVELS.get(level);
            if (preview == null) {
                UNAVAILABLE.increment();
                return naturalHeight;
            }
            int minHeight = level.getMinBuildHeight();
            if (naturalHeight <= minHeight) return naturalHeight;
            int chunkX = Math.floorDiv(x, 16);
            int chunkZ = Math.floorDiv(z, 16);
            Double published = CityShiftField.publishedShiftAtChunk(preview.context, chunkX, chunkZ);
            if (published != null) {
                EXACT.increment();
                return RoughTerrainBlend.lowerByShift(naturalHeight, minHeight,
                    preview.context.settings().maxShift(), published);
            }
            if (naturalHeight < preview.minCityHeight || naturalHeight > preview.maxCityHeight) return naturalHeight;
            int gridX = Math.floorDiv(x, 64);
            int gridZ = Math.floorDiv(z, 64);
            double potential = RoughTerrainBlend.interpolate(x, z,
                preview.potential(gridX, gridZ), preview.potential(gridX + 1, gridZ),
                preview.potential(gridX, gridZ + 1), preview.potential(gridX + 1, gridZ + 1));
            double weight = Math.min(1.0D, Math.max(0.0D, potential / preview.threshold));
            APPROXIMATE.increment();
            return RoughTerrainBlend.lower(naturalHeight, minHeight, preview.floor,
                preview.context.settings().maxShift(), weight);
        } catch (Throwable failure) {
            if (failure instanceof VirtualMachineError error) throw error;
            if (failure instanceof ThreadDeath death) throw death;
            FAILURES.increment();
            return naturalHeight;
        }
    }

    public static void clear() {
        LEVELS.clear();
        org.admany.lc2h.compat.seedgen.SeedGenerationCompat.clear();
        org.admany.lc2h.compat.preview.DhStructurePreview.clear();
        org.admany.lc2h.compat.preview.CityStructurePreview.clear();
    }

    public record CityEstimate(int floor, boolean city, float buildingChance, int minFloors, int maxFloors) { }

    public static CityEstimate estimateCity(ServerLevel level, int chunkX, int chunkZ) {
        Preview preview = LEVELS.get(level);
        if (preview == null || !ConfigManager.CITY_BLEND_ENABLED) return null;
        org.admany.lc2h.worldgen.lostcities.ChunkRoleProbe.Probe known =
            org.admany.lc2h.worldgen.lostcities.ChunkRoleProbe.peekStableTerrainProbe(
                preview.context.provider(), level.dimension(), chunkX, chunkZ);
        if (known == null) {
            try {
                known = org.admany.lc2h.worldgen.lostcities.ChunkRoleProbe.getStableTerrainProbe(
                    preview.context.provider(), level.dimension(), chunkX, chunkZ);
            } catch (RuntimeException | LinkageError failure) {
                FAILURES.increment();
            }
        }
        boolean city = known != null ? known.isCity()
            : (preview.rarity == null ? preview.centers.overlap(chunkX, chunkZ)
                : preview.rarity.getCityFactor(chunkX, chunkZ)) > preview.threshold;
        return new CityEstimate(preview.floor + (known == null ? 0 : known.cityLevel() * 6), city,
            preview.buildingChance, preview.minFloors, preview.maxFloors);
    }

    public static String probe(ServerLevel level) throws ReflectiveOperationException {
        String suffix = DhRoughTerrainPreview.class.getName().contains(".neoforge.") ? "_neoforge" : "_forge";
        String base = "com.seibel.distanthorizons.common.wrappers.";
        ClassLoader loader = DhRoughTerrainPreview.class.getClassLoader();
        Class<?> wrapperType = Class.forName(base + "world.ServerLevelWrapper" + suffix, true, loader);
        Object wrapper = wrapperType.getMethod("getWrapper", ServerLevel.class).invoke(null, level);
        Class<?> generatorType = Class.forName(base + "worldGeneration.DhRoughSurfaceGenerator" + suffix, true, loader);
        Class<?> parametersType = Class.forName(base + "worldGeneration.DhRoughSurfaceGenerator$GenParams" + suffix, true, loader);
        java.lang.reflect.Constructor<?> constructor = parametersType.getDeclaredConstructors()[0];
        constructor.setAccessible(true);
        Object parameters = constructor.newInstance(null, wrapper);
        java.lang.reflect.Method surface = java.util.Arrays.stream(generatorType.getDeclaredMethods())
            .filter(method -> method.getName().equals("findSurfaceHeight")).findFirst().orElseThrow();
        surface.setAccessible(true);
        long before = EXACT.sum() + APPROXIMATE.sum();
        long started = System.nanoTime();
        StringBuilder heights = new StringBuilder();
        for (int[] point : new int[][]{{-216, 88}, {-486, 468}, {-171, 297}, {50000, -50000}}) {
            Object height = surface.invoke(null, parameters, wrapper, point[0], point[1]);
            heights.append(' ').append(point[0]).append(',').append(point[1]).append('=').append(height);
        }
        long routed = EXACT.sum() + APPROXIMATE.sum() - before;
        if (routed == 0) throw new IllegalStateException("DH rough blend hook did not execute: " + diagnostics());
        return "DH_ROUGH_PROBE_PASS routed=" + routed + " elapsedMs="
            + (System.nanoTime() - started) / 1_000_000.0D + " heights=" + heights + " " + diagnostics();
    }

    public static String diagnostics() {
        return "roughEnabled=" + ENABLED + ", roughLevels=" + LEVELS.size()
            + ", roughPublished=" + EXACT.sum() + ", roughApproximate=" + APPROXIMATE.sum()
            + ", roughUnavailable=" + UNAVAILABLE.sum() + ", roughFailures=" + FAILURES.sum();
    }

    private static final class Preview {
        private final CityShiftField.Context context;
        private final HighwayCityCenterIndex centers;
        private final CityRarityMap rarity;
        private final int floor;
        private final int minCityHeight;
        private final int maxCityHeight;
        private final double threshold;
        private final int distance1;
        private final int distance2;
        private final double multiplier1;
        private final double multiplier2;
        private final float buildingChance;
        private final int minFloors;
        private final int maxFloors;
        private final ConcurrentHashMap<Long, Double> potentials = new ConcurrentHashMap<>();
        private final ConcurrentLinkedQueue<Long> order = new ConcurrentLinkedQueue<>();

        private Preview(CityShiftField.Context context, long seed) {
            this.context = context;
            LostCityProfile profile = context.profile();
            centers = profile.CITY_CHANCE < 0 ? null
                : new HighwayCityCenterIndex(profile.CITY_CHANCE, profile.CITY_MINRADIUS, profile.CITY_MAXRADIUS);
            rarity = profile.CITY_CHANCE < 0 ? new CityRarityMap(seed, profile.CITY_PERLIN_SCALE,
                profile.CITY_PERLIN_OFFSET, profile.CITY_PERLIN_INNERSCALE) : null;
            floor = profile.GROUNDLEVEL;
            minCityHeight = profile.CITY_MINHEIGHT;
            maxCityHeight = profile.CITY_MAXHEIGHT;
            threshold = Math.max(0.001D, profile.CITY_THRESHOLD);
            distance1 = profile.CITY_SPAWN_DISTANCE1;
            distance2 = profile.CITY_SPAWN_DISTANCE2;
            multiplier1 = profile.CITY_SPAWN_MULTIPLIER1;
            multiplier2 = profile.CITY_SPAWN_MULTIPLIER2;
            buildingChance = profile.BUILDING_CHANCE;
            minFloors = profile.BUILDING_MINFLOORS;
            maxFloors = profile.BUILDING_MAXFLOORS;
        }

        private double potential(int gridX, int gridZ) {
            long key = (long) gridX << 32 | Integer.toUnsignedLong(gridZ);
            Double existing = potentials.get(key);
            if (existing != null) return existing;
            int chunkX = gridX * 4;
            int chunkZ = gridZ * 4;
            double value = rarity == null ? centers.overlap(chunkX, chunkZ) : rarity.getCityFactor(chunkX, chunkZ);
            if (distance2 > 0) {
                double distance = Math.hypot((double) chunkX * 16, (double) chunkZ * 16);
                double multiplier = distance <= distance1 ? multiplier1 : distance >= distance2 ? multiplier2
                    : multiplier1 + (distance - distance1) / (distance2 - distance1) * (multiplier2 - multiplier1);
                value *= multiplier;
            }
            value = Math.max(0.0D, Math.min(1.0D, value));
            existing = potentials.putIfAbsent(key, value);
            if (existing != null) return existing;
            order.add(key);
            while (potentials.size() > 4096) {
                Long oldest = order.poll();
                if (oldest == null) break;
                potentials.remove(oldest);
            }
            return value;
        }
    }
}
