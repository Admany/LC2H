package org.admany.lc2h.concurrency;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import java.util.stream.Stream;

public final class CpuBudget {
    public static final int LOGICAL = Math.max(1, Runtime.getRuntime().availableProcessors());
    public static final int PHYSICAL;
    public static final int WORKERS;
    public static final String SOURCE;

    static {
        int physical = 0;
        String source = "logical";
        Integer forced = Integer.getInteger("lc2h.cpu.physical");
        if (forced != null && forced > 0) {
            physical = forced;
            source = "property";
        }
        if (physical <= 0) {
            physical = fromOshi();
            if (physical > 0) {
                source = "oshi";
            }
        }
        if (physical <= 0) {
            physical = fromSysfs();
            if (physical > 0) {
                source = "sysfs";
            }
        }
        if (physical <= 0) {
            physical = LOGICAL;
            source = "logical";
        }
        PHYSICAL = Math.max(1, Math.min(LOGICAL, physical));
        int workers = Integer.getInteger("lc2h.cpu.workers", PHYSICAL);
        WORKERS = Math.max(1, Math.min(LOGICAL, workers));
        SOURCE = source;
    }

    private CpuBudget() {
    }

    public static int share(int divisor, int min, int max) {
        return Math.max(min, Math.min(max, WORKERS / Math.max(1, divisor)));
    }

    public static String diagnostics() {
        return describe();
    }

    public static String describe() {
        return "logical=" + LOGICAL + ", physical=" + PHYSICAL + " (" + SOURCE + "), workers=" + WORKERS;
    }

    private static int fromOshi() {
        try {
            return new oshi.SystemInfo().getHardware().getProcessor().getPhysicalProcessorCount();
        } catch (Throwable t) {
            return 0;
        }
    }

    private static int fromSysfs() {
        Path root = Path.of("/sys/devices/system/cpu");
        if (!Files.isDirectory(root)) {
            return 0;
        }
        Set<String> cores = new HashSet<>();
        try (Stream<Path> cpus = Files.list(root)) {
            cpus.filter(p -> p.getFileName().toString().matches("cpu\\d+")).forEach(cpu -> {
                try {
                    Path topo = cpu.resolve("topology");
                    String pkg = Files.readString(topo.resolve("physical_package_id")).trim();
                    String core = Files.readString(topo.resolve("core_id")).trim();
                    cores.add(pkg + ":" + core);
                } catch (Exception ignored) {
                }
            });
        } catch (Exception e) {
            return 0;
        }
        return cores.size();
    }
}
