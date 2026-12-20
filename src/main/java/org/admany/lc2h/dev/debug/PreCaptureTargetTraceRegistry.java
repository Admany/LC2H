package org.admany.lc2h.dev.debug;

import mcjty.lostcities.config.LostCityProfile;
import mcjty.lostcities.varia.ChunkCoord;
import mcjty.lostcities.worldgen.IDimensionInfo;
import mcjty.lostcities.worldgen.lost.BuildingInfo;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.BulkSectionAccess;
import net.minecraft.world.level.chunk.ChunkAccess;
import org.admany.lc2h.util.runtime.Lc2hRuntimeModes;
import org.admany.lc2h.util.ResourceLocations;
import org.admany.lc2h.worldgen.scope.WorldGenScope;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

public final class PreCaptureTargetTraceRegistry {
    private static final boolean ENABLED = Boolean.parseBoolean(System.getProperty("lc2h.precaptureTrace.enabled", "false"));
    private static final String OUTPUT = System.getProperty("lc2h.precaptureTrace.output", "logs/lc2h-precapture-trace.txt").trim();
    private static final boolean TRACE_WRITES = Boolean.parseBoolean(System.getProperty("lc2h.precaptureTrace.captureWrites", "true"));
    private static final boolean TRACE_CALLER = Boolean.parseBoolean(System.getProperty("lc2h.precaptureTrace.captureCaller", "false"));
    private static final int TRACE_CALLER_DEPTH = Math.max(1, Integer.getInteger("lc2h.precaptureTrace.captureCallerDepth", 4));
    private static final ResourceLocation TARGET_DIMENSION = ResourceLocations.tryParse(
        System.getProperty("lc2h.precaptureTrace.dimension", "minecraft:overworld").trim());
    private static final BlockPos TARGET_POS = parseBlockPos(System.getProperty("lc2h.precaptureTrace.pos", "-39,4,-31"));
    private static final int TARGET_CHUNK_X = TARGET_POS == null ? 0 : TARGET_POS.getX() >> 4;
    private static final int TARGET_CHUNK_Z = TARGET_POS == null ? 0 : TARGET_POS.getZ() >> 4;
    private static final int CHUNK_RADIUS = Math.max(0, Integer.getInteger("lc2h.precaptureTrace.chunkRadius", 1));
    private static final boolean ALLOW_PARITY_WIDE_RADIUS =
        Boolean.parseBoolean(System.getProperty("lc2h.precaptureTrace.allowParityWideRadius", "false"));

    private static final ThreadLocal<ArrayDeque<TraceContext>> CURRENT = ThreadLocal.withInitial(ArrayDeque::new);
    private static final ThreadLocal<ArrayDeque<AmbientChunkContext>> AMBIENT_CHUNK_CONTEXT = ThreadLocal.withInitial(ArrayDeque::new);
    private static final ThreadLocal<PendingSectionTarget> PENDING_SECTION_TARGET = new ThreadLocal<>();
    private static final ConcurrentHashMap<String, AtomicLong> CHUNK_INVOCATIONS = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<Long, TraceRun> RUNS = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<String, Long> AMBIENT_RUNS = new ConcurrentHashMap<>();
    private static final AtomicLong RUN_SEQUENCE = new AtomicLong();
    private static final AtomicLong GLOBAL_ORDER = new AtomicLong();

    private PreCaptureTargetTraceRegistry() {
    }

    public static boolean enabled() {
        return ENABLED && TARGET_DIMENSION != null && TARGET_POS != null;
    }

    public static boolean shouldTracePosition(BlockPos pos) {
        return enabled() && Objects.equals(pos, TARGET_POS);
    }

    public static boolean shouldTraceChunk(WorldGenLevel world, ChunkAccess chunk) {
        if (!enabled() || world == null || chunk == null || world.getLevel() == null) {
            return false;
        }
        return world.getLevel().dimension().location().equals(TARGET_DIMENSION)
            && chunk.getPos().x == TARGET_CHUNK_X
            && chunk.getPos().z == TARGET_CHUNK_Z;
    }

    public static boolean shouldTraceChunk(ChunkAccess chunk) {
        return enabled()
            && chunk != null
            && chunk.getPos().x == TARGET_CHUNK_X
            && chunk.getPos().z == TARGET_CHUNK_Z;
    }

    public static void reset() {
        CURRENT.remove();
        CHUNK_INVOCATIONS.clear();
        RUNS.clear();
        AMBIENT_RUNS.clear();
        AMBIENT_CHUNK_CONTEXT.remove();
        PENDING_SECTION_TARGET.remove();
        RUN_SEQUENCE.set(0L);
        GLOBAL_ORDER.set(0L);
    }

    public static void armForUpcomingRun() {
        if (!enabled()) {
            return;
        }
        reset();
    }

    public static void recordBuildingInfo(BuildingInfo info) {
        TraceRun run = currentRun();
        if (run == null || info == null) {
            return;
        }
        run.putMeta("building.isCity", String.valueOf(info.isCity));
        run.putMeta("building.outsideChunk", String.valueOf(info.outsideChunk));
        run.putMeta("building.cityLevel", String.valueOf(info.cityLevel));
        run.putMeta("building.hasBuilding", String.valueOf(info.hasBuilding));
        run.putMeta("building.type", safeString(info.getBuildingType()));
        run.putMeta("building.sphere", safeString(info.getSphere()));
        run.event("building-info", "isCity=" + info.isCity
            + " outsideChunk=" + info.outsideChunk
            + " cityLevel=" + info.cityLevel
            + " hasBuilding=" + info.hasBuilding
            + " building=" + safeString(info.getBuildingType())
            + " sphere=" + safeString(info.getSphere()));
    }

    public static void recordControlFlowAltered(String stage, ChunkCoord coord, String detail) {
        TraceRun run = currentRun();
        if (run == null) {
            return;
        }
        run.controlFlowAltered = true;
        run.event("control-flow-altered",
            "stage=" + stage
                + " coord=" + (coord == null ? "<null>" : coord.chunkX() + "," + coord.chunkZ())
                + (detail == null || detail.isBlank() ? "" : " " + detail));
    }

    public static void recordTargetWrite(BlockPos pos, BlockState oldState, BlockState newState, String caller) {
        if (!TRACE_WRITES || !Objects.equals(pos, TARGET_POS)) {
            return;
        }
        TraceRun run = ensureActiveRun("ambient.worldgen");
        if (run == null) {
            return;
        }
        long order = GLOBAL_ORDER.incrementAndGet();
        run.event("target-write",
            "order=" + order
                + " phase=" + run.phase
                + " sourceChunk=" + currentAmbientChunkString()
                + " caller=" + caller
                + " thread=" + Thread.currentThread().getName()
                + " flags=driver-cache"
                + " old=" + safeState(oldState)
                + " new=" + safeState(newState)
                + " mixinAltered=" + run.controlFlowAltered);
    }

    public static void recordSkippedTargetWrite(BlockPos pos, BlockState currentState, BlockState attemptedState, String caller, String reason) {
        if (!TRACE_WRITES || !Objects.equals(pos, TARGET_POS)) {
            return;
        }
        TraceRun run = ensureActiveRun("ambient.worldgen");
        if (run == null) {
            return;
        }
        long order = GLOBAL_ORDER.incrementAndGet();
        run.event("target-write-skipped",
            "order=" + order
                + " phase=" + run.phase
                + " sourceChunk=" + currentAmbientChunkString()
                + " caller=" + caller
                + " thread=" + Thread.currentThread().getName()
                + " current=" + safeState(currentState)
                + " attempted=" + safeState(attemptedState)
                + " reason=" + safeString(reason)
                + " mixinAltered=" + run.controlFlowAltered);
    }

    public static void recordDecorationPlacedFeatureEnter(String placedFeature,
                                                          String configuredFeature,
                                                          String featureClass,
                                                          BlockPos origin) {
        if (!shouldTraceDecorationSequence()) {
            return;
        }
        TraceRun run = ensureActiveRun("ambient.applyBiomeDecoration.feature");
        if (run == null) {
            return;
        }
        run.phase = "applyBiomeDecoration.feature";
        run.event("placed-feature-enter",
            "sourceChunk=" + currentAmbientChunkString()
                + " origin=" + posString(origin)
                + " placedFeature=" + safeString(placedFeature)
                + " configuredFeature=" + safeString(configuredFeature)
                + " featureClass=" + safeString(featureClass));
    }

    public static void recordDecorationPlacedFeatureExit(String placedFeature,
                                                         String configuredFeature,
                                                         String featureClass,
                                                         BlockPos origin,
                                                         boolean result) {
        if (!shouldTraceDecorationSequence()) {
            return;
        }
        TraceRun run = ensureActiveRun("ambient.applyBiomeDecoration.feature");
        if (run == null) {
            return;
        }
        run.phase = "applyBiomeDecoration.feature";
        run.event("placed-feature-exit",
            "sourceChunk=" + currentAmbientChunkString()
                + " origin=" + posString(origin)
                + " result=" + result
                + " placedFeature=" + safeString(placedFeature)
                + " configuredFeature=" + safeString(configuredFeature)
                + " featureClass=" + safeString(featureClass));
    }

    public static List<String> summaryLines() {
        ArrayList<String> lines = new ArrayList<>();
        if (!ENABLED) {
            lines.add("PreCaptureTrace: disabled");
            return lines;
        }
        if (TARGET_DIMENSION == null || TARGET_POS == null) {
            lines.add("PreCaptureTrace: invalid target configuration");
            return lines;
        }
        List<TraceRun> runs = snapshotRuns();
        lines.add("PreCaptureTrace: target=" + TARGET_DIMENSION + "@" + posString(TARGET_POS)
            + " chunk=" + TARGET_CHUNK_X + "," + TARGET_CHUNK_Z
            + " chunkRadius=" + CHUNK_RADIUS
            + " effectiveChunkRadius=" + effectiveChunkRadius()
            + " runs=" + runs.size());
        for (TraceRun run : runs) {
            lines.add("PreCaptureTraceRun id=" + run.runId
                + " chunk=" + run.coord.chunkX() + "," + run.coord.chunkZ()
                + " invocation=" + run.invocation
                + " controlFlowAltered=" + run.controlFlowAltered
                + " writes=" + run.targetWriteCount()
                + " lastPhase=" + run.phase);
        }
        return lines;
    }

    public static void writeReport(MinecraftServer server) {
        if (!enabled() || server == null) {
            return;
        }
        Path path = server.getFile(OUTPUT).toPath();
        Path parent = path.getParent();
        try {
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Files.write(path, detailedLines());
        } catch (IOException ignored) {
        }
    }

    public static List<String> detailedLines() {
        ArrayList<String> lines = new ArrayList<>();
        if (!ENABLED) {
            lines.add("PreCaptureTrace disabled");
            return lines;
        }
        lines.add("PreCaptureTrace targetDimension=" + TARGET_DIMENSION);
        lines.add("PreCaptureTrace targetChunk=" + TARGET_CHUNK_X + "," + TARGET_CHUNK_Z);
        lines.add("PreCaptureTrace targetPos=" + posString(TARGET_POS));
        lines.add("PreCaptureTrace mode=" + Lc2hRuntimeModes.modeSummary());
        for (TraceRun run : snapshotRuns()) {
            lines.add("");
            lines.add("Run id=" + run.runId + " chunk=" + run.coord.chunkX() + "," + run.coord.chunkZ() + " invocation=" + run.invocation);
            for (Map.Entry<String, String> entry : run.meta.entrySet()) {
                lines.add("  meta " + entry.getKey() + "=" + entry.getValue());
            }
            for (String event : run.eventsSnapshot()) {
                lines.add("  " + event);
            }
        }
        return lines;
    }

    public static String captureCaller() {
        return captureCallerIfEnabled();
    }

    public static String captureCallerIfEnabled() {
        if (!enabled()) {
            return "unknown";
        }
        if (!TRACE_CALLER) {
            return "caller-disabled";
        }
        String callerChain = StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE)
            .walk(stream -> stream
                .filter(frame -> !frame.getClassName().equals(PreCaptureTargetTraceRegistry.class.getName()))
                .filter(frame -> !shouldSkipCallerFrame(frame.getClassName()))
                .limit(TRACE_CALLER_DEPTH)
                .map(frame -> frame.getClassName() + "#" + frame.getMethodName())
                .collect(Collectors.joining(" <= ")));
        return callerChain == null || callerChain.isBlank() ? "unknown" : callerChain;
    }

    private static boolean shouldSkipCallerFrame(String className) {
        if (className == null || className.isBlank()) {
            return true;
        }
        if (className.startsWith("org.admany.lc2h.mixin.")) {
            return true;
        }
        return className.equals("mcjty.lostcities.worldgen.ChunkDriver")
            || className.equals("net.minecraft.world.level.LevelWriter")
            || className.equals("net.minecraft.world.level.LevelAccessor")
            || className.equals("net.minecraft.world.level.CommonLevelAccessor")
            || className.equals("net.minecraft.world.level.WorldGenLevel")
            || className.equals("net.minecraft.world.level.chunk.ProtoChunk")
            || className.equals("net.minecraft.world.level.chunk.LevelChunk")
            || className.equals("net.minecraft.world.level.chunk.LevelChunkSection")
            || className.equals("net.minecraft.world.level.chunk.BulkSectionAccess")
            || className.equals("net.minecraft.server.level.WorldGenRegion");
    }

    private static TraceRun currentRun() {
        ArrayDeque<TraceContext> stack = CURRENT.get();
        TraceContext context = stack.peek();
        return context == null ? null : RUNS.get(context.runId);
    }

    private static TraceRun ensureActiveRun(String phase) {
        TraceRun run = currentRun();
        if (run != null) {
            return run;
        }
        if (!enabled()) {
            return null;
        }
        String ambientKey = TARGET_DIMENSION + "|" + TARGET_CHUNK_X + "," + TARGET_CHUNK_Z + "|" + phase;
        long runId = AMBIENT_RUNS.computeIfAbsent(ambientKey, ignored -> {
            long createdRunId = RUN_SEQUENCE.incrementAndGet();
            ChunkCoord coord = new ChunkCoord(ResourceKey.create(Registries.DIMENSION, TARGET_DIMENSION), TARGET_CHUNK_X, TARGET_CHUNK_Z);
            TraceRun ambient = new TraceRun(createdRunId, coord, 0L);
            ambient.phase = phase;
            ambient.putMeta("mode", Lc2hRuntimeModes.modeSummary());
            ambient.putMeta("baselineMode", String.valueOf(Lc2hRuntimeModes.baselineMode()));
            ambient.putMeta("dimension", TARGET_DIMENSION.toString());
            ambient.putMeta("chunk", TARGET_CHUNK_X + "," + TARGET_CHUNK_Z);
            ambient.putMeta("targetChunk", TARGET_CHUNK_X + "," + TARGET_CHUNK_Z);
            ambient.putMeta("targetPos", posString(TARGET_POS));
            ambient.putMeta("lifecycleId", String.valueOf(WorldGenScope.activeLifecycleId()));
            ambient.putMeta("featurePhase", phase);
            ambient.putMeta("thread", Thread.currentThread().getName());
            ambient.putMeta("generatedAt", Instant.now().toString());
            ambient.event("ambient-start", "phase=" + phase + " target write captured outside Lost Cities traced phase");
            RUNS.put(createdRunId, ambient);
            return createdRunId;
        });
        return RUNS.get(runId);
    }

    private static List<TraceRun> snapshotRuns() {
        return RUNS.values().stream()
            .sorted(Comparator.comparingLong(run -> run.runId))
            .toList();
    }

    private static boolean shouldTraceDecorationSequence() {
        if (!enabled()) {
            return false;
        }
        AmbientChunkContext current = currentAmbientChunkContext();
        return current != null
            && "applyBiomeDecoration".equals(current.phase)
            && current.chunkX == TARGET_CHUNK_X
            && current.chunkZ == TARGET_CHUNK_Z;
    }

    private static int effectiveChunkRadius() {
        if (Lc2hRuntimeModes.anyWorldParityRun() && !ALLOW_PARITY_WIDE_RADIUS) {
            return 0;
        }
        return CHUNK_RADIUS;
    }

    private static String currentAmbientChunkString() {
        AmbientChunkContext current = currentAmbientChunkContext();
        if (current == null) {
            return "unknown";
        }
        return current.chunkX + "," + current.chunkZ + "@" + current.phase;
    }

    private static AmbientChunkContext currentAmbientChunkContext() {
        ArrayDeque<AmbientChunkContext> stack = AMBIENT_CHUNK_CONTEXT.get();
        return stack.peek();
    }

    private static BlockPos parseBlockPos(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String[] parts = raw.trim().split(",");
        if (parts.length != 3) {
            return null;
        }
        try {
            return new BlockPos(
                Integer.parseInt(parts[0].trim()),
                Integer.parseInt(parts[1].trim()),
                Integer.parseInt(parts[2].trim()));
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private static String safeProfile(LostCityProfile profile) {
        return profile == null || profile.getName() == null ? "unknown" : profile.getName();
    }

    private static String safeState(BlockState state) {
        return state == null ? "<null>" : state.toString();
    }

    private static String safeString(Object value) {
        return value == null ? "unknown" : String.valueOf(value);
    }

    private static String safeString(ValueSupplier supplier) {
        try {
            return safeString(supplier.get());
        } catch (Throwable ignored) {
            return "unknown";
        }
    }

    private static String chunkKey(IDimensionInfo provider, ChunkCoord coord, WorldGenLevel world) {
        return dimensionString(resolveDimension(provider, coord, world)) + "|" + coord.chunkX() + "," + coord.chunkZ();
    }

    private static String dimensionString(ResourceKey<Level> dimension) {
        return dimension == null || dimension.location() == null ? "unknown" : dimension.location().toString();
    }

    private static ResourceKey<Level> resolveDimension(IDimensionInfo provider, ChunkCoord coord, WorldGenLevel world) {
        if (world != null && world.getLevel() != null) {
            return world.getLevel().dimension();
        }
        if (provider != null) {
            ResourceKey<Level> dimension = provider.dimension();
            if (dimension != null) {
                return dimension;
            }
            return provider.getType();
        }
        return coord == null ? null : coord.dimension();
    }

    private static String posString(BlockPos pos) {
        return pos == null ? "<null>" : pos.getX() + "," + pos.getY() + "," + pos.getZ();
    }

    private interface ValueSupplier {
        Object get() throws Exception;
    }

    private record TraceContext(long runId) {
    }

    private record AmbientChunkContext(String phase, int chunkX, int chunkZ) {
    }

    private record PendingSectionTarget(BlockPos pos, int localX, int localY, int localZ) {
    }

    private static final class TraceRun {
        private final long runId;
        private final ChunkCoord coord;
        private final long invocation;
        private final LinkedHashMap<String, String> meta = new LinkedHashMap<>();
        private final List<String> events = new ArrayList<>();
        private volatile String phase = "generate";
        private volatile boolean controlFlowAltered;

        private TraceRun(long runId, ChunkCoord coord, long invocation) {
            this.runId = runId;
            this.coord = coord;
            this.invocation = invocation;
        }

        private void putMeta(String key, String value) {
            synchronized (meta) {
                meta.put(key, value == null ? "unknown" : value);
            }
        }

        private void event(String stage, String detail) {
            String line = String.format(Locale.ROOT,
                "%s stage=%s order=%d thread=%s detail=%s",
                Instant.now(),
                stage,
                GLOBAL_ORDER.incrementAndGet(),
                Thread.currentThread().getName(),
                detail == null ? "" : detail);
            synchronized (events) {
                events.add(line);
            }
        }

        private long targetWriteCount() {
            synchronized (events) {
                return events.stream().filter(line -> line.contains("stage=target-write")).count();
            }
        }

        private List<String> eventsSnapshot() {
            synchronized (events) {
                return new ArrayList<>(events);
            }
        }
    }
}
