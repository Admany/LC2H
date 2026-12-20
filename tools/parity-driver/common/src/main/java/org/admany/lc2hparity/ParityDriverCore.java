package org.admany.lc2hparity;

import java.io.IOException;
import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.logging.Level;
import java.util.logging.Logger;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;

public final class ParityDriverCore {
    private static final Logger LOGGER = Logger.getLogger("lc2hparity");

    public interface Compat {
        void generate(ServerLevel level, int chunkX, int chunkZ, boolean fullStatus);

        double averageTickMs(MinecraftServer server);

        String version();
    }

    private ParityDriverCore() {
    }

    public static void onServerStarted(MinecraftServer server, Compat compat) {
        int radius = Integer.getInteger("lc2hparity.radius", -1);
        if (radius < 0) {
            return;
        }
        String mode = System.getProperty("lc2hparity.mode", "parity").trim().toLowerCase(Locale.ROOT);
        int centerX = Integer.getInteger("lc2hparity.centerX", 0);
        int centerZ = Integer.getInteger("lc2hparity.centerZ", 0);
        Thread thread = new Thread(() -> {
            try {
                if (mode.equals("commands")) {
                    runCommands(server, compat);
                } else if (mode.equals("throughput")) {
                    throughput(server, compat, centerX, centerZ, radius);
                    dumpFlightRecordings();

                    Runtime.getRuntime().halt(0);
                } else {
                    parity(server, compat, centerX, centerZ, radius);
                }
            } catch (Throwable failure) {
                LOGGER.log(Level.SEVERE, "LC2H_PARITY_RUN_FAILED", failure);
            } finally {
                server.execute(() -> server.halt(false));
            }
        }, "lc2h-parity-driver");
        thread.setDaemon(true);
        thread.start();
    }

    @SuppressWarnings("unchecked")
    private static com.mojang.brigadier.CommandDispatcher<net.minecraft.commands.CommandSourceStack> dispatcher(Object commands) throws Exception {
        for (java.lang.reflect.Method method : commands.getClass().getMethods()) {
            if (method.getParameterCount() == 0 && com.mojang.brigadier.CommandDispatcher.class.isAssignableFrom(method.getReturnType())) {
                return (com.mojang.brigadier.CommandDispatcher<net.minecraft.commands.CommandSourceStack>) method.invoke(commands);
            }
        }
        for (java.lang.reflect.Field field : commands.getClass().getDeclaredFields()) {
            if (com.mojang.brigadier.CommandDispatcher.class.isAssignableFrom(field.getType())) {
                field.setAccessible(true);
                return (com.mojang.brigadier.CommandDispatcher<net.minecraft.commands.CommandSourceStack>) field.get(commands);
            }
        }
        StringBuilder names = new StringBuilder();
        for (java.lang.reflect.Method method : commands.getClass().getMethods()) {
            names.append(method.getName()).append(','); 
        }
        throw new IllegalStateException("no command dispatcher accessor in " + names);
    }

    private static volatile long commandStartNanos;

    private static net.minecraft.commands.CommandSourceStack commandSource(MinecraftServer server) throws Exception {
        String spec = System.getProperty("lc2hparity.fakePlayer", "").trim();
        if (spec.isEmpty()) {
            return server.createCommandSourceStack();
        }
        String[] xz = spec.split(",");
        ServerLevel level = server.overworld();
        Class<?> factory = null;
        for (String name : new String[] {"net.neoforged.neoforge.common.util.FakePlayerFactory",
            "net.minecraftforge.common.util.FakePlayerFactory"}) {
            try {
                factory = Class.forName(name);
                break;
            } catch (ClassNotFoundException ignored) {
            }
        }
        if (factory == null) {
            throw new IllegalStateException("no FakePlayerFactory");
        }
        net.minecraft.server.level.ServerPlayer player = (net.minecraft.server.level.ServerPlayer)
            factory.getMethod("getMinecraft", ServerLevel.class).invoke(null, level);
        player.setPos(Double.parseDouble(xz[0]), 100.0D, Double.parseDouble(xz[1]));
        net.minecraft.commands.CommandSource sink = (net.minecraft.commands.CommandSource) java.lang.reflect.Proxy.newProxyInstance(
            ParityDriverCore.class.getClassLoader(), new Class<?>[] {net.minecraft.commands.CommandSource.class},
            (proxy, method, args) -> {
                if (args != null && args.length == 1 && args[0] instanceof net.minecraft.network.chat.Component) {
                    long ms = (System.nanoTime() - commandStartNanos) / 1_000_000L;
                    LOGGER.info("LC2H_LOCATE_MSG t=+" + ms + "ms " + ((net.minecraft.network.chat.Component) args[0]).getString());
                    return null;
                }
                if (method.getReturnType() == boolean.class) {
                    return Boolean.TRUE;
                }
                return null;
            });
        return server.createCommandSourceStack().withEntity(player).withSource(sink);
    }

    private static Thread startTickProbe(MinecraftServer server, java.util.concurrent.atomic.AtomicBoolean stop) {
        Thread probe = new Thread(() -> {
            long count = 0;
            long sum = 0;
            long max = 0;
            while (!stop.get()) {
                long t0 = System.nanoTime();
                try {
                    java.util.concurrent.CompletableFuture<Integer> pending = server.submit(() -> 0);
                    try {
                        pending.get(300, java.util.concurrent.TimeUnit.MILLISECONDS);
                    } catch (java.util.concurrent.TimeoutException slow) {
                        StringBuilder trace = new StringBuilder();
                        for (java.util.Map.Entry<Thread, StackTraceElement[]> entry : Thread.getAllStackTraces().entrySet()) {
                            if (entry.getKey().getName().equals("Server thread")) {
                                int shown = 0;
                                for (StackTraceElement frame : entry.getValue()) {
                                    trace.append("\n    at ").append(frame);
                                    if (++shown >= 22) {
                                        break;
                                    }
                                }
                            }
                        }
                        LOGGER.info("LC2H_LOCATE_STALL server thread:" + trace);
                        pending.get();
                    }
                    Thread.sleep(50);
                } catch (Throwable ignored) {
                    break;
                }
                long ms = (System.nanoTime() - t0) / 1_000_000L - 50;
                count++;
                sum += Math.max(0, ms);
                max = Math.max(max, ms);
            }
            LOGGER.info("LC2H_LOCATE_TICKPROBE samples=" + count + " avgLatencyMs=" + (count == 0 ? 0 : sum / count)
                + " maxLatencyMs=" + max);
        }, "lc2h-tick-probe");
        probe.setDaemon(true);
        probe.start();
        return probe;
    }

    private static void runCommands(MinecraftServer server, Compat compat) throws Exception {
        String[] commands = System.getProperty("lc2hparity.commands", "").split(";");
        int pregen = Integer.getInteger("lc2hparity.pregen", -1);
        if (pregen >= 0) {
            int cx = Integer.getInteger("lc2hparity.centerX", 0) >> 4;
            int cz = Integer.getInteger("lc2hparity.centerZ", 0) >> 4;
            ServerLevel level = server.overworld();
            for (int z = cz - pregen; z <= cz + pregen; z++) {
                for (int x = cx - pregen; x <= cx + pregen; x++) {
                    int px = x;
                    int pz = z;
                    server.submit(() -> compat.generate(level, px, pz, true)).join();
                }
            }
            LOGGER.info("LC2H_LOCATE_PREGEN done radius=" + pregen);
            Thread.sleep(Integer.getInteger("lc2hparity.preWait", 0) * 1000L);
        }
        int planRadius = Integer.getInteger("lc2hparity.plan", -1);
        if (planRadius >= 0) {
            dumpPlan(server.overworld(), Integer.getInteger("lc2hparity.centerX", 0) >> 4,
                Integer.getInteger("lc2hparity.centerZ", 0) >> 4, planRadius);
        }
        int waitSeconds = Integer.getInteger("lc2hparity.commandWait", 0);
        net.minecraft.commands.CommandSourceStack stack = server.submit(() -> {
            try {
                return commandSource(server);
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }).get();
        for (String raw : commands) {
            String command = raw.replace('|', ' ').trim();
            if (command.isEmpty()) {
                continue;
            }
            String outcome;
            java.util.concurrent.atomic.AtomicBoolean stopProbe = new java.util.concurrent.atomic.AtomicBoolean(false);
            Thread probe = startTickProbe(server, stopProbe);
            commandStartNanos = System.nanoTime();
            try {
                outcome = server.submit(() -> {
                    try {
                        int result = dispatcher(server.getCommands()).execute(command, stack);
                        return "OK result=" + result;
                    } catch (IllegalStateException noDispatcher) {
                        try {
                            server.getCommands().getClass().getMethod("performPrefixedCommand", net.minecraft.commands.CommandSourceStack.class, String.class).invoke(server.getCommands(), server.createCommandSourceStack(), command);
                            return "DISPATCHED";
                        } catch (Throwable failure) {
                            return "FAIL " + failure;
                        }
                    } catch (com.mojang.brigadier.exceptions.CommandSyntaxException syntax) {
                        return "SYNTAX " + syntax.getMessage();
                    } catch (Throwable failure) {
                        return "FAIL " + failure;
                    }
                }).get();
            } catch (Throwable failure) {
                outcome = "FAIL " + failure;
            }
            LOGGER.info("LC2H_PARITY_COMMAND " + command + " -> " + outcome + " (sync " + (System.nanoTime() - commandStartNanos) / 1_000_000L + "ms)");
            if (waitSeconds > 0) {
                Thread.sleep(waitSeconds * 1000L);
            }
            stopProbe.set(true);
            probe.join(5000L);
        }
        LOGGER.info("LC2H_PARITY_COMMANDS_DONE");
    }

    private static void parity(MinecraftServer server, Compat compat, int centerX, int centerZ, int radius) {
        ServerLevel level = server.overworld();
        long start = System.nanoTime();
        int chunks = 0;
        for (int z = centerZ - radius - 1; z <= centerZ + radius + 1; z++) {
            for (int x = centerX - radius - 1; x <= centerX + radius + 1; x++) {
                int cx = x, cz = z;
                server.submit(() -> compat.generate(level, cx, cz, false)).join();
            }
        }
        for (int z = centerZ - radius; z <= centerZ + radius; z++) {
            for (int x = centerX - radius; x <= centerX + radius; x++) {
                int cx = x, cz = z;
                server.submit(() -> compat.generate(level, cx, cz, true)).join();
                chunks++;
            }
        }
        double seconds = (System.nanoTime() - start) / 1e9;
        awaitDeferredTrees();
        int settle = Integer.getInteger("lc2hparity.settleSeconds", 0);
        if (settle > 0) {
            try {
                Thread.sleep(settle * 1000L);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        }
        server.submit(() -> server.saveAllChunks(true, true, true)).join();
        dumpPlan(level, centerX, centerZ, radius);
        logLc2hDiagnostics();
        LOGGER.info(String.format(Locale.ROOT, "LC2H_PARITY_RUN_DONE mode=parity mc=%s chunks=%d seconds=%.2f",
            compat.version(), chunks, seconds));
    }

    private static void dumpPlan(ServerLevel level, int centerX, int centerZ, int radius) {
        try {
            Class<?> lc = Class.forName("mcjty.lostcities.LostCities");
            Object imp = lc.getField("lostCitiesImp").get(null);
            Object info = imp.getClass().getMethod("getLostInfo", net.minecraft.world.level.Level.class).invoke(imp, level);
            if (info == null) {
                LOGGER.warning("plan dump: no Lost Cities info for the overworld");
                return;
            }
            java.lang.reflect.Method chunkInfo = Class.forName("mcjty.lostcities.api.ILostCityInformation")
                .getMethod("getChunkInfo", int.class, int.class);
            Class<?> api = Class.forName("mcjty.lostcities.api.ILostChunkInfo");
            String[] getters = {"isCity", "getBuildingType", "getBuildingId", "getCityLevel", "getNumFloors",
                "getNumCellars", "getRailType", "getRailLevel", "getRuinLevel", "getMaxHighwayLevel",
                "getCityStyle", "getMultiBuildingInfo", "getExplosions"};
            StringBuilder out = new StringBuilder();
            for (int z = centerZ - radius; z <= centerZ + radius; z++) {
                for (int x = centerX - radius; x <= centerX + radius; x++) {
                    Object ci = chunkInfo.invoke(info, x, z);
                    out.append(x).append(',').append(z);
                    for (String g : getters) {
                        out.append(' ').append(g.replaceFirst("^(get|is)", "")).append('=');
                        try {
                            out.append(describe(api.getMethod(g).invoke(ci)));
                        } catch (Throwable t) {
                            out.append("!").append(t.getClass().getSimpleName());
                        }
                    }
                    out.append('\n');
                }
            }
            Path file = Path.of("plan-dump.txt").toAbsolutePath();
            Files.writeString(file, out.toString(), StandardCharsets.UTF_8);
            LOGGER.info("LC2H_PARITY_PLAN_DUMPED " + file);
        } catch (Throwable t) {
            LOGGER.log(Level.WARNING, "plan dump failed", t);
        }
    }

    private static String describe(Object v) {
        if (v == null) {
            return "-";
        }
        if (v instanceof java.util.Collection<?> c) {
            return "n" + c.size();
        }
        if (v instanceof Number || v instanceof Boolean || v instanceof CharSequence || v instanceof Enum<?>
            || v.getClass().getName().endsWith("ResourceLocation")) {
            return String.valueOf(v).replace(' ', '_');
        }
        for (String m : new String[]{"getName", "getId", "name"}) {
            try {
                return describe(v.getClass().getMethod(m).invoke(v));
            } catch (Throwable ignored) {
            }
        }
        if (v.getClass().isRecord()) {
            StringBuilder sb = new StringBuilder("{");
            for (var c : v.getClass().getRecordComponents()) {
                try {
                    sb.append(c.getName()).append(':').append(describe(c.getAccessor().invoke(v))).append(';');
                } catch (Throwable ignored) {
                }
            }
            return sb.append('}').toString();
        }
        String s = String.valueOf(v);
        return s.contains("@") ? v.getClass().getSimpleName() : s.replace(' ', '_');
    }

    private static void throughput(MinecraftServer server, Compat compat, int centerX, int centerZ, int radius)
        throws InterruptedException {
        ServerLevel level = server.overworld();
        int window = Math.max(16, Integer.getInteger("lc2hparity.window", 512));
        int warmup = Integer.getInteger("lc2hparity.warmupRadius", 0);
        if (warmup > 0) {
            long w0 = System.nanoTime();
            forceSquare(server, level, centerX - 400, centerZ - 400, warmup, window);
            LOGGER.info(String.format(Locale.ROOT, "LC2H_PARITY_WARMUP_DONE radius=%d seconds=%.2f", warmup,
                (System.nanoTime() - w0) / 1e9));
        }
        ArrayDeque<ChunkPos> pending = new ArrayDeque<>();

        for (int z = centerZ - radius; z <= centerZ + radius; z++) {
            for (int x = centerX - radius; x <= centerX + radius; x++) {
                pending.add(new ChunkPos(x, z));
            }
        }
        int total = pending.size();
        List<ChunkPos> inFlight = new ArrayList<>();
        com.sun.management.ThreadMXBean threads = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
        long alloc0 = threads.getTotalThreadAllocatedBytes();
        com.sun.management.OperatingSystemMXBean os =
            (com.sun.management.OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean();
        long cpu0 = os.getProcessCpuTime();
        long gcMs0 = gcMillis();
        long gcCount0 = gcCount();
        double tickSum = 0;
        double tickMax = 0;
        int tickSamples = 0;
        long start = System.nanoTime();
        int done = 0;
        while (done < total) {
            List<ChunkPos> toForce = new ArrayList<>();
            while (inFlight.size() + toForce.size() < window && !pending.isEmpty()) {
                toForce.add(pending.poll());
            }
            List<ChunkPos> finished = server.submit(() -> {
                for (ChunkPos pos : toForce) {
                    level.setChunkForced(pos.x, pos.z, true);
                }
                List<ChunkPos> ready = new ArrayList<>();
                for (ChunkPos pos : inFlight) {
                    if (level.getChunkSource().getChunkNow(pos.x, pos.z) != null) {
                        ready.add(pos);
                    }
                }
                for (ChunkPos pos : ready) {
                    level.setChunkForced(pos.x, pos.z, false);
                }
                return ready;
            }).join();
            inFlight.addAll(toForce);
            inFlight.removeAll(finished);
            done += finished.size();
            double tick = compat.averageTickMs(server);
            tickSum += tick;
            tickMax = Math.max(tickMax, tick);
            tickSamples++;
            Thread.sleep(50);
        }
        double seconds = (System.nanoTime() - start) / 1e9;
        long allocBytes = threads.getTotalThreadAllocatedBytes() - alloc0;
        double cpuSeconds = (os.getProcessCpuTime() - cpu0) / 1e9;
        String line = String.format(Locale.ROOT,
            "LC2H_PARITY_RUN_DONE mode=throughput mc=%s chunks=%d seconds=%.2f chunksPerSec=%.1f avgTickMs=%.2f maxAvgTickMs=%.2f"
                + " allocMbPerChunk=%.2f gcCount=%d gcMs=%d window=%d cpuMsPerChunk=%.1f avgCores=%.2f",
            compat.version(), total, seconds, total / seconds, tickSamples == 0 ? 0 : tickSum / tickSamples, tickMax,
            allocBytes / 1048576.0 / total, gcCount() - gcCount0, gcMillis() - gcMs0, window,
            cpuSeconds * 1000.0 / total, cpuSeconds / seconds);
        LOGGER.info(line);
        logLc2hDiagnostics();
        String out = System.getProperty("lc2hparity.resultFile", "").trim();
        if (!out.isEmpty()) {
            try {
                Files.writeString(Path.of(out), line + System.lineSeparator(), StandardCharsets.UTF_8);
            } catch (IOException e) {
                LOGGER.log(Level.WARNING, "could not write " + out, e);
            }
        }
    }

    private static void awaitDeferredTrees() {
        long settleMs = Long.getLong("lc2hparity.settleMs", 0L);
        if (settleMs <= 0L) {
            return;
        }
        java.lang.reflect.Method ready = null;
        java.lang.reflect.Method pending = null;
        for (ClassLoader loader : new ClassLoader[] {
            ParityDriverCore.class.getClassLoader(), Thread.currentThread().getContextClassLoader() }) {
            if (loader == null || ready != null) {
                continue;
            }
            try {
                Class<?> type = Class.forName("org.admany.lc2h.worldgen.lostcities.DeferredTreeQueue", true, loader);
                ready = type.getMethod("readyCountAll");
                pending = type.getMethod("pendingCountAll");
            } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            }
        }
        long deadline = System.currentTimeMillis() + settleMs;
        int quiet = 0;
        try {
            while (System.currentTimeMillis() < deadline && quiet < 10) {
                int r = ready == null ? 0 : (Integer) ready.invoke(null);
                quiet = r == 0 ? quiet + 1 : 0;
                Thread.sleep(100L);
            }
            LOGGER.info("LC2H_PARITY_SETTLE ready=" + (ready == null ? -1 : ready.invoke(null))
                + " pending=" + (pending == null ? -1 : pending.invoke(null)));
        } catch (Exception ignored) {
        }
    }

    private static void logLc2hDiagnostics() {
        String[] classes = {
            "org.admany.lc2h.worldgen.terrain.NaturalHeightSampler",
            "org.admany.lc2h.worldgen.terrain.CityShiftField",
            "org.admany.lc2h.worldgen.noise.ColumnNoisePool",
            "org.admany.lc2h.worldgen.noise.NativeNoiseHandles",
            "org.admany.lc2h.worldgen.noise.NoiseFillSkip", "org.admany.lc2h.worldgen.lostcities.CityFeatureGuard",
            "org.admany.lc2h.concurrency.CpuBudget",
            "org.admany.lc2h.worldgen.Determinism", "org.admany.lc2h.worldgen.PaletteDrawProbe", "org.admany.lc2h.worldgen.sched.FeatureOrder"
        };
        for (String name : classes) {
            Throwable last = null;
            boolean done = false;
            for (ClassLoader loader : new ClassLoader[] {
                ParityDriverCore.class.getClassLoader(), Thread.currentThread().getContextClassLoader() }) {
                if (loader == null || done) {
                    continue;
                }
                try {
                    Class<?> type = Class.forName(name, true, loader);
                    Object value = type.getMethod("diagnostics").invoke(null);
                    LOGGER.info("LC2H_PARITY_DIAG " + type.getSimpleName() + ": " + value);
                    done = true;
                } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
                    last = failure;
                }
            }
            if (!done) {
                LOGGER.info("LC2H_PARITY_DIAG " + name + " unavailable: " + last);
            }
        }
    }

    private static void forceSquare(MinecraftServer server, ServerLevel level, int centerX, int centerZ, int radius,
                                    int window) throws InterruptedException {
        ArrayDeque<ChunkPos> pending = new ArrayDeque<>();
        for (int z = centerZ - radius; z <= centerZ + radius; z++) {
            for (int x = centerX - radius; x <= centerX + radius; x++) {
                pending.add(new ChunkPos(x, z));
            }
        }
        int total = pending.size();
        List<ChunkPos> inFlight = new ArrayList<>();
        int done = 0;
        while (done < total) {
            List<ChunkPos> toForce = new ArrayList<>();
            while (inFlight.size() + toForce.size() < window && !pending.isEmpty()) {
                toForce.add(pending.poll());
            }
            List<ChunkPos> finished = server.submit(() -> {
                for (ChunkPos pos : toForce) {
                    level.setChunkForced(pos.x, pos.z, true);
                }
                List<ChunkPos> ready = new ArrayList<>();
                for (ChunkPos pos : inFlight) {
                    if (level.getChunkSource().getChunkNow(pos.x, pos.z) != null) {
                        ready.add(pos);
                    }
                }
                for (ChunkPos pos : ready) {
                    level.setChunkForced(pos.x, pos.z, false);
                }
                return ready;
            }).join();
            inFlight.addAll(toForce);
            inFlight.removeAll(finished);
            done += finished.size();
            Thread.sleep(50);
        }
    }

    private static void dumpFlightRecordings() {
        String out = System.getProperty("lc2hparity.jfrDump", "").trim();
        if (out.isEmpty()) {
            return;
        }
        try {
            for (jdk.jfr.Recording recording : jdk.jfr.FlightRecorder.getFlightRecorder().getRecordings()) {
                if (recording.getState() == jdk.jfr.RecordingState.RUNNING) {
                    recording.dump(Path.of(out));
                    LOGGER.info("LC2H_PARITY_JFR_DUMPED " + out);
                    return;
                }
            }
        } catch (Throwable t) {
            LOGGER.log(Level.WARNING, "JFR dump failed", t);
        }
    }

    private static long gcMillis() {
        long sum = 0;
        for (GarbageCollectorMXBean gc : ManagementFactory.getGarbageCollectorMXBeans()) {
            sum += Math.max(0, gc.getCollectionTime());
        }
        return sum;
    }

    private static long gcCount() {
        long sum = 0;
        for (GarbageCollectorMXBean gc : ManagementFactory.getGarbageCollectorMXBeans()) {
            sum += Math.max(0, gc.getCollectionCount());
        }
        return sum;
    }
}
