package org.admany.lc2h.mixin;

import org.admany.lc2h.util.runtime.Lc2hRuntimeModes;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.List;
import java.util.Set;

public final class Lc2hMixinConfigPlugin implements IMixinConfigPlugin {
    private static final Logger LOGGER = LogManager.getLogger("LC2H-MixinPlugin");
    private static final Set<String> ALWAYS_ALLOWED = Set.of(
        "org.admany.lc2h.mixin.lostcities.config.MixinConfig",
        "org.admany.lc2h.mixin.lostcities.dimension.MixinDefaultDimensionInfoThreadLocal",
        "org.admany.lc2h.mixin.accessor.minecraft.ServerChunkCacheInvoker"
    );
    private static volatile boolean announced;
    private static final Set<String> DISABLED_MIXINS = java.util.Arrays.stream(
            System.getProperty("lc2h.disableMixins", "").split(","))
        .map(String::trim).filter(s -> !s.isEmpty()).collect(java.util.stream.Collectors.toUnmodifiableSet());
    private static final boolean NEOFORGE = classPresent("net.neoforged.fml.loading.FMLLoader");
    private static final boolean MODERN_MC = classResourcePresent("net/minecraft/server/permissions/PermissionSet.class");
    private static final boolean NEW_NOISE_ENGINE = classResourcePresent("net/minecraft/world/level/levelgen/ChunkTerrainBuilder.class");
    private static final boolean PLANNED_BUILDING_INFO = classResourcePresent(
        "mcjty/lostcities/worldgen/plan/ChunkPlanner.class");

    @Override
    public void onLoad(String mixinPackage) {
        org.admany.lc2h.worldgen.terrain.ZerixDensityLink.register();
        if (Lc2hRuntimeModes.baselineMode() && !announced) {
            announced = true;
            LOGGER.warn("[LC2H] Baseline mode active. LC2H gameplay mixins are disabled for A/B world parity export, except profile-resolution support mixins.");
        }
    }

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        if (NEOFORGE && !Lc2hMixinConfigPlugin.class.getName().contains(".neoforge.")) {
            return false;
        }
        if (!DISABLED_MIXINS.isEmpty()) {
            String simple = mixinClassName.substring(mixinClassName.lastIndexOf('.') + 1);
            if (DISABLED_MIXINS.contains(simple)) {
                LOGGER.warn("[LC2H] mixin disabled by -Dlc2h.disableMixins: {}", simple);
                return false;
            }
        }
        if (mixinClassName.endsWith(".MixinChunkMapParallelWorldgen")) {
            boolean foreignScheduler = classResourcePresent("com/ishland/c2me/base/ModuleEntryPoint.class")
                || classResourcePresent("com/misanthropy/fastchunkgen/FastChunkGen.class")
                || classResourcePresent("com/misanthropy/fastchunkgen/rewrites/chunkio/common/C2MEStorageThread.class");
            boolean on = !NEOFORGE && (Boolean.getBoolean("lc2h.parallelWorldgen") || lc2h$featureOrder()) && !foreignScheduler;
            LOGGER.info("[LC2H] parallel worldgen steps: {} (foreign scheduler present: {})", on, foreignScheduler);
            return on;
        }
        if (mixinClassName.endsWith(".MixinServerChunkCacheFeatureOrder")) {
            boolean foreignScheduler = classResourcePresent("com/ishland/c2me/base/ModuleEntryPoint.class")
                || classResourcePresent("com/misanthropy/fastchunkgen/FastChunkGen.class");
            return !NEOFORGE && lc2h$featureOrder() && !foreignScheduler;
        }
        if (mixinClassName.endsWith(".MixinNormalNoiseNative")) {
            return !NEOFORGE && !Lc2hRuntimeModes.baselineMode()
                && !"false".equalsIgnoreCase(System.getProperty("lc2h.nativeNoise", "true"));
        }
        if (mixinClassName.endsWith(".MixinUtilWorkerBudget")) {
            return !NEOFORGE && !Lc2hRuntimeModes.baselineMode()
                && !"false".equalsIgnoreCase(System.getProperty("lc2h.cpu.vanillaWorkers", "true"));
        }
        if (mixinClassName.endsWith(".MixinNoiseBasedChunkGeneratorFillSkip")
            || mixinClassName.endsWith(".MixinNoiseChunkFillSkip")) {
            return noiseGroupAvailable() && !Lc2hRuntimeModes.baselineMode()
                && !"false".equalsIgnoreCase(System.getProperty("lc2h.noiseSkip", "true"))
                && !classResourcePresent("io/github/steveplays28/noisium/Noisium.class")
                && !classResourcePresent("com/ishland/c2me/base/ModuleEntryPoint.class")
                && !classResourcePresent("com/ishland/c2me/opts/worldgen/general/ModuleEntryPoint.class");
        }
        if (mixinClassName.endsWith(".MixinNoiseChunkColumnReuse")
            || mixinClassName.endsWith(".MixinNoiseBasedChunkGeneratorColumnReuse")
            || mixinClassName.endsWith(".NoiseChunkFlatCacheAccessor")
            || mixinClassName.endsWith(".NoiseChunkCacheOnceAccessor")
            || mixinClassName.endsWith(".NoiseChunkCache2DAccessor")
            || mixinClassName.endsWith(".NoiseBasedChunkGeneratorInvoker")
            || mixinClassName.endsWith(".MixinSurfaceSystemBiomeCache")
            || mixinClassName.endsWith(".BiomeManagerAccessor")
            || mixinClassName.endsWith(".MixinNoiseBasedAquiferAirSkip")
            || mixinClassName.endsWith(".AquiferFluidStatusAccessor")
            || mixinClassName.endsWith(".NormalNoiseAccessor")
            || mixinClassName.endsWith(".PerlinNoiseAccessor")
            || mixinClassName.endsWith(".ImprovedNoiseAccessor")) {
            if (NEW_NOISE_ENGINE && !Boolean.getBoolean("lc2h.neoforge.noise.modern") && lc2h$modernIncompatible(mixinClassName)) {
                return false;
            }
            return noiseGroupAvailable() && !Lc2hRuntimeModes.baselineMode();
        }
        if ("org.admany.lc2h.mixin.minecraft.worldgen.MixinWorldGenRegionPreCaptureTrace".equals(mixinClassName)
            || "org.admany.lc2h.mixin.minecraft.worldgen.MixinPlacedFeaturePreCaptureTrace".equals(mixinClassName)) {
            return Boolean.parseBoolean(System.getProperty("lc2h.precaptureTrace.enabled", "false"));
        }
        if ("org.admany.lc2h.mixin.lostcities.palette.MixinGenerationContextDrawProbe".equals(mixinClassName)) {
            return Boolean.getBoolean("lc2h.debug.paletteDraws");
        }
        if ("org.admany.lc2h.mixin.lostcities.palette.MixinGenerationContextFallbackProbe".equals(mixinClassName)) {
            return Boolean.parseBoolean(System.getProperty("lc2h.debug.paletteFallback", "false"));
        }
        if ("org.admany.lc2h.mixin.lostcities.building.MixinBuildingInfo".equals(mixinClassName)) {
            return !PLANNED_BUILDING_INFO && Boolean.parseBoolean(System.getProperty("lc2h.concurrentBuildingInfo", "false"));
        }
        if ("org.admany.lc2h.mixin.lostcities.building.MixinNativeBuildingInfoCharacteristicsCache".equals(mixinClassName)) {
            return !PLANNED_BUILDING_INFO && !Boolean.parseBoolean(System.getProperty("lc2h.concurrentBuildingInfo", "false"));
        }
        if ("org.admany.lc2h.mixin.lostcities.building.MixinPlannedBuildingInfo".equals(mixinClassName)) {
            return PLANNED_BUILDING_INFO && !Lc2hRuntimeModes.baselineMode();
        }
        if ("org.admany.lc2h.mixin.lostcities.highway.MixinIntercityHighwayBoundedCache".equals(mixinClassName)) {
            return !PLANNED_BUILDING_INFO && !Lc2hRuntimeModes.baselineMode();
        }
        if (!Lc2hRuntimeModes.baselineMode()) {
            return true;
        }
        return ALWAYS_ALLOWED.contains(mixinClassName);
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
    }

    @Override
    public List<String> getMixins() {
        return null;
    }

    @Override
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
    }

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
    }

    private static boolean classPresent(String name) {
        try {
            Class.forName(name, false, Lc2hMixinConfigPlugin.class.getClassLoader());
            return true;
        } catch (ClassNotFoundException ignored) {
            return false;
        }
    }

    private static boolean noiseGroupAvailable() {
        return !NEOFORGE || !"false".equalsIgnoreCase(System.getProperty("lc2h.neoforge.noise", "true"));
    }

    private static boolean lc2h$modernIncompatible(String mixinClassName) {
        return mixinClassName.endsWith(".MixinNoiseChunkColumnReuse")
            || mixinClassName.endsWith(".MixinNoiseBasedChunkGeneratorColumnReuse")
            || mixinClassName.endsWith(".NoiseChunkFlatCacheAccessor")
            || mixinClassName.endsWith(".NoiseChunkCacheOnceAccessor")
            || mixinClassName.endsWith(".NoiseChunkCache2DAccessor")
            || mixinClassName.endsWith(".NoiseBasedChunkGeneratorInvoker")
            || mixinClassName.endsWith(".MixinNoiseBasedAquiferAirSkip");
    }

    private static boolean lc2h$featureOrder() {
        return !Lc2hRuntimeModes.baselineMode()
            && !"false".equalsIgnoreCase(System.getProperty("lc2h.deterministic", "true"))
            && !"false".equalsIgnoreCase(System.getProperty("lc2h.featureOrder", "true"));
    }

    private static boolean classResourcePresent(String name) {
        ClassLoader loader = Lc2hMixinConfigPlugin.class.getClassLoader();
        ClassLoader contextLoader = Thread.currentThread().getContextClassLoader();
        return loader.getResource(name) != null
            || contextLoader != null && contextLoader.getResource(name) != null;
    }
}
