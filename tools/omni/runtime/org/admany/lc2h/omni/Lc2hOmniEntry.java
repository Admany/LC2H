package org.admany.lc2h.omni;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;

public final class Lc2hOmniEntry {
    public Lc2hOmniEntry() throws Exception {
        String tag = OmniVersion.tag();
        if (tag == null) {
            throw new IllegalStateException("LC2H omni jar does not support Minecraft " + OmniVersion.mcVersion());
        }
        ClassLoader loader = Lc2hOmniEntry.class.getClassLoader();
        Class<?> main = Class.forName(OmniVersion.ROOT + tag + ".LC2H", true, loader);
        main.getDeclaredConstructor().newInstance();
        registerSubscribers(tag, loader);
    }

    private static void registerSubscribers(String tag, ClassLoader loader) throws Exception {
        Object modBus = modBus();
        Object gameBus = Class.forName("net.neoforged.neoforge.common.NeoForge", true, loader).getField("EVENT_BUS").get(null);
        Method register = Class.forName("net.neoforged.bus.api.IEventBus", true, loader).getMethod("register", Object.class);
        String dist = currentDist(loader);
        try (InputStream in = loader.getResourceAsStream("META-INF/lc2h/" + tag + ".subscribers")) {
            if (in == null) {
                return;
            }
            BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
            String line;
            while ((line = reader.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty()) {
                    continue;
                }
                String[] parts = line.split("\\|");
                if (parts.length < 3 || !parts[2].contains(dist)) {
                    continue;
                }
                Class<?> type = Class.forName(parts[0], true, loader);
                register.invoke(isModBus(parts[1], type, loader) ? modBus : gameBus, type);
            }
        }
    }

    private static Object modBus() throws Exception {
        Class<?> contextType = Class.forName("net.neoforged.fml.ModLoadingContext");
        Object context = contextType.getMethod("get").invoke(null);
        Object container = contextType.getMethod("getActiveContainer").invoke(context);
        Class<?> containerType = Class.forName("net.neoforged.fml.ModContainer");
        return containerType.getMethod("getEventBus").invoke(container);
    }

    private static String currentDist(ClassLoader loader) {
        try {
            Class<?> env = Class.forName("net.neoforged.fml.loading.FMLEnvironment", true, loader);
            try {
                return String.valueOf(env.getField("dist").get(null));
            } catch (ReflectiveOperationException ignored) {
            }
            try {
                return String.valueOf(env.getMethod("getDist").invoke(null));
            } catch (ReflectiveOperationException ignored) {
            }
        } catch (Throwable ignored) {
        }
        try {
            Class<?> loaderType = Class.forName("net.neoforged.fml.loading.FMLLoader", true, loader);
            Object current = loaderType.getMethod("getCurrent").invoke(null);
            return String.valueOf(current.getClass().getMethod("getDist").invoke(current));
        } catch (Throwable ignored) {
        }
        return loader.getResource("net/minecraft/client/Minecraft.class") != null ? "CLIENT" : "DEDICATED_SERVER";
    }

    private static boolean isModBus(String declared, Class<?> type, ClassLoader loader) {
        if ("MOD".equals(declared)) {
            return true;
        }
        if ("GAME".equals(declared)) {
            return false;
        }
        Class<?> marker = null;
        for (String name : new String[] {"net.neoforged.fml.event.IModBusEvent", "net.neoforged.bus.api.IModBusEvent", "net.neoforged.neoforge.event.IModBusEvent"}) {
            try {
                marker = Class.forName(name, false, loader);
                break;
            } catch (ClassNotFoundException ignored) {
            }
        }
        if (marker == null) {
            return false;
        }
        for (Method method : type.getDeclaredMethods()) {
            boolean subscribed = false;
            for (java.lang.annotation.Annotation a : method.getAnnotations()) {
                if (a.annotationType().getSimpleName().equals("SubscribeEvent")) {
                    subscribed = true;
                }
            }
            if (subscribed && method.getParameterCount() > 0 && marker.isAssignableFrom(method.getParameterTypes()[0])) {
                return true;
            }
        }
        return false;
    }}
