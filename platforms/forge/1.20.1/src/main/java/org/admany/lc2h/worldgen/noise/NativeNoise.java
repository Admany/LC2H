package org.admany.lc2h.worldgen.noise;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Locale;

public final class NativeNoise {
    public static final int ABI = 2;
    public static final boolean AVAILABLE;
    public static final String STATUS;

    static {
        boolean ok = false;
        String status;
        if ("false".equalsIgnoreCase(System.getProperty("lc2h.native", "true"))) {
            status = "disabled by -Dlc2h.native=false";
        } else {
            try {
                Path library = locate();
                if (library == null) {
                    status = "no native library for " + platform();
                } else {
                    System.load(library.toAbsolutePath().toString());
                    int abi = abiVersion();
                    ok = abi == ABI;
                    status = ok ? "loaded " + library : "ABI mismatch: library " + abi + ", expected " + ABI;
                }
            } catch (Throwable t) {
                status = "load failed: " + t;
            }
        }
        AVAILABLE = ok;
        STATUS = status;
    }

    private NativeNoise() {
    }

    private static String platform() {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        String arch = System.getProperty("os.arch", "").toLowerCase(Locale.ROOT);
        String osPart = os.contains("win") ? "windows" : os.contains("mac") ? "macos" : "linux";
        String archPart = arch.equals("amd64") || arch.equals("x86_64") ? "x86_64" : arch;
        return osPart + "-" + archPart;
    }

    private static Path locate() throws IOException {
        String explicit = System.getProperty("lc2h.native.path", "").trim();
        if (!explicit.isEmpty()) {
            Path path = Path.of(explicit);
            return Files.isRegularFile(path) ? path : null;
        }
        String platform = platform();
        String file = platform.startsWith("windows") ? "lc2h_kernels.dll"
            : platform.startsWith("macos") ? "liblc2h_kernels.dylib" : "liblc2h_kernels.so";
        String resource = "/natives/" + platform + "/" + file;
        try (InputStream in = NativeNoise.class.getResourceAsStream(resource)) {
            if (in == null) {
                return null;
            }
            byte[] bytes = in.readAllBytes();
            Path dir = Path.of(System.getProperty("java.io.tmpdir"), "lc2h-native",
                Integer.toHexString(java.util.Arrays.hashCode(bytes)));
            Files.createDirectories(dir);
            Path target = dir.resolve(file);
            if (!Files.isRegularFile(target) || Files.size(target) != bytes.length) {
                Path tmp = Files.createTempFile(dir, "lc2h", ".part");
                Files.write(tmp, bytes);
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            }
            return target;
        }
    }

    public static native int abiVersion();

    public static native long createPerlin(double inputFactor, double valueFactor, double[] amplitudes,
                                           byte[] present, double[] origins, byte[] perms);

    public static native long createNormal(long first, long second, double valueFactor);

    public static native void normalBatch(long handle, double[] xyz, double[] out, int n);

    public static native double normalValue(long handle, double x, double y, double z);
}
