package org.admany.lc2h.omni;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class OmniVersion {
    public static final String ROOT = "org.admany.lc2h.neoforge.";

    private static final String[][] TAGS = {
        {"1.21.1", "v1211"},
        {"1.21.11", "v12111"},
        {"26.1.2", "v2612"},
        {"26.2", "v262"},
        {"26.3", "v263"},
        {"26.4", "v264"}
    };

    private static String mcVersion;
    private static String tag;
    private static boolean resolved;

    private OmniVersion() {
    }

    public static synchronized String tag() {
        resolve();
        return tag;
    }

    public static synchronized String mcVersion() {
        resolve();
        return mcVersion;
    }

    public static boolean matches(String candidate) {
        String active = tag();
        return active != null && active.equals(candidate);
    }

    private static void resolve() {
        if (resolved) {
            return;
        }
        String detected = fromCommandLine();
        if (detected == null) {
            detected = fromLoader();
        }
        if (detected == null) {
            detected = fromVersionJson();
        }
        mcVersion = detected;
        tag = detected == null ? null : toTag(detected);
        resolved = true;
        System.out.println("[LC2H-OMNI] minecraft=" + detected + " module=" + tag);
    }

    private static String toTag(String version) {
        for (String[] entry : TAGS) {
            if (entry[0].equals(version)) {
                return entry[1];
            }
        }
        String best = null;
        int bestLen = -1;
        for (String[] entry : TAGS) {
            if ((version.startsWith(entry[0] + ".") || version.startsWith(entry[0] + "-")) && entry[0].length() > bestLen) {
                best = entry[1];
                bestLen = entry[0].length();
            }
        }
        return best;
    }

    private static String fromCommandLine() {
        try {
            String command = System.getProperty("sun.java.command");
            String found = scan(command);
            if (found != null) {
                return found;
            }
        } catch (Throwable ignored) {
        }
        try {
            String[] args = ProcessHandle.current().info().arguments().orElse(new String[0]);
            for (int i = 0; i < args.length - 1; i++) {
                if ("--fml.mcVersion".equals(args[i])) {
                    return args[i + 1];
                }
            }
            for (String arg : args) {
                if (arg.startsWith("--fml.mcVersion=")) {
                    return arg.substring("--fml.mcVersion=".length());
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static String scan(String command) {
        if (command == null) {
            return null;
        }
        Matcher matcher = Pattern.compile("--fml\\.mcVersion[= ]+([^\\s]+)").matcher(command);
        return matcher.find() ? matcher.group(1) : null;
    }

    private static String fromLoader() {
        try {
            Class<?> loader = Class.forName("net.neoforged.fml.loading.FMLLoader");
            Object info = null;
            for (String name : new String[] {"versionInfo", "getVersionInfo"}) {
                try {
                    info = loader.getMethod(name).invoke(null);
                    if (info != null) {
                        break;
                    }
                } catch (ReflectiveOperationException ignored) {
                }
            }
            if (info == null) {
                try {
                    Object current = loader.getMethod("getCurrent").invoke(null);
                    for (String name : new String[] {"getVersionInfo", "versionInfo"}) {
                        try {
                            info = current.getClass().getMethod(name).invoke(current);
                            if (info != null) {
                                break;
                            }
                        } catch (ReflectiveOperationException ignored) {
                        }
                    }
                } catch (ReflectiveOperationException ignored) {
                }
            }
            if (info != null) {
                for (String name : new String[] {"mcVersion", "getMcVersion", "minecraftVersion"}) {
                    try {
                        Object value = info.getClass().getMethod(name).invoke(info);
                        if (value != null) {
                            return value.toString();
                        }
                    } catch (ReflectiveOperationException ignored) {
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static String fromVersionJson() {
        try {
            ClassLoader loader = Thread.currentThread().getContextClassLoader();
            if (loader == null) {
                loader = OmniVersion.class.getClassLoader();
            }
            try (InputStream in = loader.getResourceAsStream("version.json")) {
                if (in == null) {
                    return null;
                }
                String text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
                Matcher matcher = Pattern.compile("\"id\"\\s*:\\s*\"([^\"]+)\"").matcher(text);
                if (matcher.find()) {
                    return matcher.group(1);
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }
}
