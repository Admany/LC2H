package org.admany.lc2h.dev.debug;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import mcjty.lostcities.config.LostCityProfile;
import mcjty.lostcities.config.ProfileSetup;
import mcjty.lostcities.setup.Config;
import mcjty.lostcities.worldgen.lost.BuildingInfo;
import mcjty.lostcities.worldgen.lost.City;
import mcjty.lostcities.worldgen.lost.MultiChunk;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraftforge.fml.loading.FMLPaths;
import org.admany.lc2h.LC2H;
import org.admany.lc2h.data.cache.FeatureCache;
import org.admany.lc2h.data.cache.LostCitiesCacheBridge;
import org.admany.lc2h.dev.diagnostics.BuildingInfoDiagnostics;
import org.admany.lc2h.dev.diagnostics.CriticalMixinHookValidator;
import org.admany.lc2h.dev.diagnostics.LifecycleTortureTracker;
import org.admany.lc2h.dev.diagnostics.Lc2hTimingRegistry;
import org.admany.lc2h.util.log.ChatMessenger;
import org.admany.lc2h.worldgen.async.planner.AsyncMultiChunkPlanner;
import org.admany.lc2h.worldgen.async.planner.AsyncBuildingInfoPlanner;
import org.admany.lc2h.worldgen.async.planner.PlannerBatchQueue;
import org.admany.lc2h.worldgen.dag.LostCityDagScheduler;
import org.admany.lc2h.worldgen.apply.ShadowMutationTraceRegistry;
import org.admany.lc2h.worldgen.lostcities.ChunkRoleProbe;
import org.admany.lc2h.worldgen.lostcities.DeferredTreeEventHandler;
import org.admany.lc2h.worldgen.lostcities.FastMultiChunkPlanner;
import org.admany.lc2h.worldgen.lostcities.LostCityProfileOverrideManager;
import org.admany.lc2h.worldgen.lostcities.MultiChunkPlanningCache;
import org.admany.lc2h.worldgen.apply.ShadowBlockMutationApplier;
import org.admany.lc2h.worldgen.lostcities.TreeCompatTracker;

import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class DebugCommands {
    private static final SuggestionProvider<CommandSourceStack> PROFILE_SUGGESTIONS = (context, builder) -> {
        ensureProfilesInitialized();
        return SharedSuggestionProvider.suggest(LostCityProfileOverrideManager.discoverProfileNames(profileSearchDirs()), builder);
    };

    private static int blendMap(CommandContext<CommandSourceStack> context, int radiusChunks) {
        net.minecraft.server.level.ServerPlayer player = context.getSource().getPlayer();
        if (player == null) {
            emitDiagnosticLine(context.getSource(), "blend map: must be run by a player");
            return 0;
        }
        for (String line : org.admany.lc2h.worldgen.terrain.ShiftFieldDebug.renderMap(
            player.serverLevel(), player.blockPosition(), radiusChunks)) {
            emitDiagnosticLine(context.getSource(), line);
        }
        return 1;
    }

    private static int blendSlope(CommandContext<CommandSourceStack> context, int radiusChunks) {
        net.minecraft.server.level.ServerPlayer player = context.getSource().getPlayer();
        if (player == null) {
            emitDiagnosticLine(context.getSource(), "blend slope: must be run by a player");
            return 0;
        }
        for (String line : org.admany.lc2h.worldgen.terrain.ShiftFieldDebug.slopeReport(
            player.serverLevel(), player.blockPosition(), radiusChunks)) {
            emitDiagnosticLine(context.getSource(), line);
        }
        return 1;
    }

    public static void appendTo(LiteralArgumentBuilder<CommandSourceStack> root) {
        root.then(Commands.literal("diagnostics")
                .requires(source -> source.hasPermission(2))
                .executes(context -> {
                    emitDiagnosticLine(context.getSource(), "DAG: " + LostCityDagScheduler.diagnostics());
                    emitDiagnosticLine(context.getSource(), "DistantHorizons: " + org.admany.lc2h.compat.DHCompat.diagnostics());
                    emitDiagnosticLine(context.getSource(), "MultiChunk: " + AsyncMultiChunkPlanner.telemetrySummary());
                    emitDiagnosticLine(context.getSource(), "FastMultiChunkPlanner: " + FastMultiChunkPlanner.diagnostics());
                    emitDiagnosticLine(context.getSource(), "TerrainOwner: Minecraft NoiseChunk native-density coordinate transform (single shaper)");
                    emitDiagnosticLine(context.getSource(), "MountainCityBlend: " + org.admany.lc2h.worldgen.terrain.MountainCityBlendDiagnostics.diagnostics());
                    emitDiagnosticLine(context.getSource(), "CityShiftField: " + org.admany.lc2h.worldgen.terrain.CityShiftField.diagnostics());
                    emitDiagnosticLine(context.getSource(), "NaturalHeight: " + org.admany.lc2h.worldgen.terrain.NaturalHeightSampler.diagnostics());
                    emitDiagnosticLine(context.getSource(), "MountainCityReservation: " + org.admany.lc2h.worldgen.terrain.MountainCityReservationPlanner.diagnostics());
                    emitDiagnosticLine(context.getSource(), "CityTerrainPlanBridge: " + org.admany.lc2h.worldgen.terrain.CityTerrainPlanBridge.diagnostics());
                    emitDiagnosticLine(context.getSource(), "MultiChunkPlanCache: " + MultiChunkPlanningCache.diagnostics());
                    emitDiagnosticLine(context.getSource(), "MultiBuildingFootprints: " + org.admany.lc2h.worldgen.lostcities.MultiBuildingFootprintRegistry.diagnostics());
                    emitDiagnosticLine(context.getSource(), "CityStructureProtection: " + org.admany.lc2h.worldgen.lostcities.CityStructureProtection.diagnostics());
                    emitDiagnosticLine(context.getSource(), "BiomeInfoRuntimeCache: " + org.admany.lc2h.data.cache.BiomeInfoRuntimeCache.diagnostics());
                    emitDiagnosticLine(context.getSource(), "BuildingInfoPlanner: " + AsyncBuildingInfoPlanner.telemetrySummary());
                    for (String line : MultiChunkParityHarness.summaryLines()) {
                        emitDiagnosticLine(context.getSource(), line);
                    }
                    for (String line : WorldParityLegacyArtifacts.summaryLines()) {
                        emitDiagnosticLine(context.getSource(), line);
                    }
                    for (String line : LifecycleTortureTracker.summaryLines()) {
                        emitDiagnosticLine(context.getSource(), line);
                    }
                    emitDiagnosticLine(context.getSource(), "CriticalHooks note: verifiedUnseen=target resolved but never observed, blocked=upstream prerequisite observed first, unresolved=target could not be proven, failed=target lookup broke in this runtime");
                    for (String line : CriticalMixinHookValidator.summaryLines()) {
                        emitDiagnosticLine(context.getSource(), line);
                    }
                    for (String line : BuildingInfoDiagnostics.summaryLines()) {
                        emitDiagnosticLine(context.getSource(), line);
                    }
                    for (String line : topTimingLines(8)) {
                        emitDiagnosticLine(context.getSource(), line);
                    }
                    emitDiagnosticLine(context.getSource(), "Trees: " + DeferredTreeEventHandler.capturedTreeDiagnostics());
                    emitDiagnosticLine(context.getSource(), "TreePolicy: " + org.admany.lc2h.worldgen.lostcities.TreeCapturePolicy.diagnostics());
                    emitDiagnosticLine(context.getSource(), "VineCleaner: " + org.admany.lc2h.worldgen.cleanup.VineClusterCleaner.diagnostics());
                    emitDiagnosticLine(context.getSource(), "TerrainClearance: " + org.admany.lc2h.worldgen.lostcities.CityTerrainClearance.diagnostics());
                    for (String line : TreeCompatTracker.summaryLines()) {
                        emitDiagnosticLine(context.getSource(), line);
                    }
                    emitDiagnosticLine(context.getSource(), "ShadowApply: " + ShadowBlockMutationApplier.diagnostics());
                    for (String line : ShadowMutationTraceRegistry.summaryLines()) {
                        emitDiagnosticLine(context.getSource(), line);
                    }
                    for (String line : PreCaptureTargetTraceRegistry.summaryLines()) {
                        emitDiagnosticLine(context.getSource(), line);
                    }
                    emitDiagnosticLine(context.getSource(), "LostCitiesDiskCache: " + LostCitiesCacheBridge.diagnostics());
                    emitDiagnosticLine(context.getSource(), "LostCitiesGenerationLock: " + org.admany.lc2h.worldgen.lostcities.LostCitiesGenerationLocks.diagnostics());
                    return 1;
                }))
            .then(Commands.literal("whyflat")
                .requires(source -> source.hasPermission(2))
                .executes(context -> {
                    net.minecraft.server.level.ServerPlayer player = context.getSource().getPlayer();
                    if (player == null) {
                        emitDiagnosticLine(context.getSource(), "whyflat: must be run by a player");
                        return 0;
                    }
                    for (String line : org.admany.lc2h.worldgen.terrain.CityBlendDebugger.explain(
                        player.serverLevel(), player.blockPosition())) {
                        emitDiagnosticLine(context.getSource(), line);
                    }
                    return 1;
                }))
            .then(Commands.literal("blend")
                .requires(source -> source.hasPermission(2))
                .executes(context -> {
                    emitDiagnosticLine(context.getSource(), "shift field: "
                        + org.admany.lc2h.worldgen.terrain.CityShiftField.ShiftSettings.current().describe());
                    emitDiagnosticLine(context.getSource(),
                        org.admany.lc2h.worldgen.terrain.CityShiftField.diagnostics());
                    emitDiagnosticLine(context.getSource(),
                        org.admany.lc2h.worldgen.terrain.NaturalHeightSampler.diagnostics());
                    return 1;
                })
                .then(Commands.literal("map")
                    .executes(ctx -> blendMap(ctx, 24))
                    .then(Commands.argument("radiusChunks", IntegerArgumentType.integer(4, 96))
                        .executes(ctx -> blendMap(ctx, IntegerArgumentType.getInteger(ctx, "radiusChunks")))))
                .then(Commands.literal("slope")
                    .executes(ctx -> blendSlope(ctx, 8))
                    .then(Commands.argument("radiusChunks", IntegerArgumentType.integer(1, 32))
                        .executes(ctx -> blendSlope(ctx, IntegerArgumentType.getInteger(ctx, "radiusChunks")))))
                .then(Commands.literal("clear")
                    .executes(context -> {
                        org.admany.lc2h.worldgen.terrain.CityShiftField.clear();
                        org.admany.lc2h.worldgen.terrain.NaturalHeightSampler.clear();
                        ChatMessenger.success(context.getSource(),
                            "Cleared shift field and natural height caches. Newly generated chunks will rebuild them.");
                        return 1;
                    })))
            .then(Commands.literal("profile")
                .requires(source -> source.hasPermission(2))
                .then(Commands.argument("profile", StringArgumentType.word())
                    .suggests(PROFILE_SUGGESTIONS)
                    .executes(DebugCommands::setProfileOverride)))
            .then(Commands.literal("outsideprofile")
                .requires(source -> source.hasPermission(2))
                .then(Commands.argument("profile", StringArgumentType.word())
                    .suggests(PROFILE_SUGGESTIONS)
                    .executes(DebugCommands::setOutsideProfileOverride)));
    }

    private static List<String> topTimingLines(int limit) {
        return Lc2hTimingRegistry.snapshot().entrySet().stream()
            .filter(entry -> entry.getValue().count() > 0L && entry.getValue().totalNs() > 0L)
            .sorted(Comparator.comparingLong((Map.Entry<String, Lc2hTimingRegistry.TimingSnapshot> entry) -> entry.getValue().totalNs()).reversed())
            .limit(Math.max(1, limit))
            .map(entry -> {
                Lc2hTimingRegistry.TimingSnapshot timing = entry.getValue();
                return String.format(Locale.ROOT,
                    "Hotpath %s: count=%d total=%.3fms avg=%.3fms max=%.3fms",
                    entry.getKey(),
                    timing.count(),
                    timing.totalNs() / 1_000_000.0D,
                    timing.avgNs() / 1_000_000.0D,
                    timing.maxNs() / 1_000_000.0D);
            })
            .toList();
    }

    private static void emitDiagnosticLine(CommandSourceStack source, String line) {
        ChatMessenger.info(source, line);
        LC2H.LOGGER.info("[LC2H] {}", line);
    }

    private static int setProfileOverride(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();
        String requestedProfile = StringArgumentType.getString(context, "profile");
        String profileName = resolveProfile(requestedProfile);
        if (profileName == null) {
            ChatMessenger.error(source, "Unknown Lost Cities profile '" + requestedProfile + "'. Put custom profiles in config/lostcities/profiles.");
            return 0;
        }

        ResourceKey<Level> dimension = source.getLevel().dimension();
        LostCityProfileOverrideManager.setOverride(dimension, profileName);
        LifecycleTortureTracker.onProfileOverride(dimension, profileName);
        Config.resetProfileCache();
        clearGenerationCachesForProfileSwitch();

        ChatMessenger.success(source, "Succeeded: Lost Cities profile '" + profileName + "' is now forced for " + dimension.location() + ". Fresh chunks only; existing generated chunks are not overwritten.");
        ChatMessenger.error(source, "Risky: changing profiles mid-world can create seams, terrain mismatches, or broken transitions between old and new chunks. Back up the world first.");
        LC2H.LOGGER.warn("Forced Lost Cities profile '{}' for dimension {} via /lc2h profile. Existing chunks are not rewritten.", profileName, dimension.location());
        return 1;
    }

    private static int setOutsideProfileOverride(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();
        String requestedProfile = StringArgumentType.getString(context, "profile");
        String profileName = resolveProfile(requestedProfile);
        if (profileName == null) {
            ChatMessenger.error(source, "Unknown Lost Cities outside profile '" + requestedProfile + "'. Put custom profiles in config/lostcities/profiles.");
            return 0;
        }

        ResourceKey<Level> dimension = source.getLevel().dimension();
        LostCityProfileOverrideManager.setOutsideOverride(dimension, profileName);
        LifecycleTortureTracker.onOutsideProfileOverride(dimension, profileName);
        Config.resetProfileCache();
        clearGenerationCachesForProfileSwitch();

        ChatMessenger.success(source, "Succeeded: Lost Cities outside profile '" + profileName + "' is now forced for " + dimension.location() + ". Fresh chunks only; existing generated chunks are not overwritten.");
        ChatMessenger.error(source, "Risky: changing outside profiles mid-world can create edge seams, sphere-border mismatches, or broken transitions between old and new chunks. Back up the world first.");
        LC2H.LOGGER.warn("Forced Lost Cities outside profile '{}' for dimension {} via /lc2h outsideprofile. Existing chunks are not rewritten.", profileName, dimension.location());
        return 1;
    }

    private static String resolveProfile(String requestedProfile) {
        if (requestedProfile == null || requestedProfile.isBlank()) {
            return null;
        }
        String profileName = requestedProfile.trim();
        ensureProfilesInitialized();

        if (LostCityProfileOverrideManager.hasKnownProfile(profileName)) {
            return profileName;
        }

        LostCityProfile loaded = LostCityProfileOverrideManager.loadProfileFromDisk(profileName, profileSearchDirs()).orElse(null);
        if (loaded != null) {
            ProfileSetup.STANDARD_PROFILES.put(profileName, loaded);
            return profileName;
        }

        return null;
    }

    private static void ensureProfilesInitialized() {
        if (!ProfileSetup.STANDARD_PROFILES.isEmpty()) {
            return;
        }
        try {
            ProfileSetup.setupProfiles();
        } catch (Throwable t) {
            LC2H.LOGGER.debug("Unable to eagerly initialize Lost Cities profiles for command suggestions: {}", t.getMessage());
        }
    }

    private static List<Path> profileSearchDirs() {
        Path config = FMLPaths.CONFIGDIR.get();
        return List.of(
            config.resolve("lostcities").resolve("profiles"),
            config.resolve("lostcities")
        );
    }

    private static void clearGenerationCachesForProfileSwitch() {
        try {
            FeatureCache.clear();
        } catch (Throwable t) {
            LC2H.LOGGER.debug("Failed to clear LC2H feature cache after profile switch: {}", t.getMessage());
        }
        try {
            ChunkRoleProbe.clear();
        } catch (Throwable t) {
            LC2H.LOGGER.debug("Failed to clear LC2H chunk role cache after profile switch: {}", t.getMessage());
        }
        try {
            PlannerBatchQueue.shutdown();
        } catch (Throwable t) {
            LC2H.LOGGER.debug("Failed to clear LC2H planner batches after profile switch: {}", t.getMessage());
        }
        try {
            BuildingInfo.cleanCache();
            City.cleanCache();
            MultiChunk.cleanCache();
        } catch (Throwable t) {
            LC2H.LOGGER.debug("Failed to clear Lost Cities caches after profile switch: {}", t.getMessage());
        }
    }

}
