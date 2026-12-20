package org.admany.lc2hparity;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.logging.Level;
import java.util.logging.Logger;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;

public final class ClientUiProbe {
    private static final Logger LOGGER = Logger.getLogger("lc2hparity");
    private static final String CONFIG_SCREEN = "org.admany.lc2h.neoforge.client.gui.Lc2hConfigScreen";
    private static int titleTicks;
    private static int readyTicks;
    private static int step = -1;
    private static int stepTicks;
    private static Screen title;
    private static Screen opened;

    private ClientUiProbe() {
    }

    public static void tick() {
        try {
            Minecraft mc = Minecraft.getInstance();
            Object current = currentScreen(mc);
            if (step < 0) {
                titleTicks++;
                boolean loaded = mc.isGameLoadFinished();
                if (titleTicks % 100 == 0) {
                    LOGGER.info("LC2H_UI waiting screen=" + (current == null ? "null" : current.getClass().getName()) + " loaded=" + loaded);
                }
                if (loaded && current instanceof Screen && !current.getClass().getName().contains("Overlay")) {
                    readyTicks++;
                    if (readyTicks == 60) {
                        title = (Screen) current;
                        step = 0;
                        stepTicks = 0;
                        LOGGER.info("LC2H_UI start from " + current.getClass().getName());
                    }
                } else {
                    readyTicks = 0;
                }
                return;
            }
            stepTicks++;
            if (step == 0) {
                Constructor<?> constructor = Class.forName(CONFIG_SCREEN).getConstructor(Screen.class);
                opened = (Screen) constructor.newInstance(title);
                setScreen(mc, opened);
                LOGGER.info("LC2H_UI opened " + opened.getClass().getName());
                advance();
            } else if (step == 1 && stepTicks == 30) {
                shot(mc, "config-open");
                advance();
            } else if (step == 2 && stepTicks == 20) {
                int width = invokeInt(opened, "width");
                int height = invokeInt(opened, "height");
                LOGGER.info("LC2H_UI size " + width + "x" + height);
                click(opened, width / 2.0, height / 2.0);
                scroll(opened, width / 2.0, height / 2.0, -4.0);
                advance();
            } else if (step == 3 && stepTicks == 20) {
                shot(mc, "config-after-scroll");
                advance();
            } else if (step == 4 && stepTicks == 20) {
                int width = invokeInt(opened, "width");
                int height = invokeInt(opened, "height");
                for (int i = 0; i < 6; i++) {
                    scroll(opened, width / 2.0, height / 2.0, -6.0);
                }
                advance();
            } else if (step == 5 && stepTicks == 20) {
                shot(mc, "config-bottom");
                advance();
            } else if (step == 6 && stepTicks == 20) {
                key(opened, 256);
                advance();
            } else if (step == 7 && stepTicks == 20) {
                Object now = currentScreen(mc);
                boolean closed = now != null && !now.getClass().getName().equals(CONFIG_SCREEN);
                LOGGER.info("LC2H_UI after escape screen=" + (now == null ? "null" : now.getClass().getSimpleName()) + " closed=" + closed);
                LOGGER.info("LC2H_UI_DONE");
                Runtime.getRuntime().halt(0);
            }
        } catch (Throwable failure) {
            LOGGER.log(Level.SEVERE, "LC2H_UI_FAILED", failure);
            Runtime.getRuntime().halt(2);
        }
    }

    private static void advance() {
        step++;
        stepTicks = 0;
    }

    private static void shot(Minecraft mc, String name) throws Exception {
        for (Method method : Class.forName("net.minecraft.client.Screenshot").getMethods()) {
            Class<?>[] types = method.getParameterTypes();
            if (method.getName().equals("grab") && types.length == 2 && types[0] == Minecraft.class && types[1] == boolean.class) {
                method.invoke(null, mc, false);
                LOGGER.info("LC2H_UI screenshot requested " + name);
                return;
            }
        }
        throw new IllegalStateException("no Screenshot.grab(Minecraft, boolean)");
    }

    private static void click(Screen screen, double x, double y) throws Exception {
        Class<?> infoClass = Class.forName("net.minecraft.client.input.MouseButtonInfo");
        Object info = infoClass.getConstructor(int.class, int.class).newInstance(0, 0);
        Class<?> eventClass = Class.forName("net.minecraft.client.input.MouseButtonEvent");
        Object event = eventClass.getConstructor(double.class, double.class, infoClass).newInstance(x, y, info);
        Method method = screen.getClass().getMethod("mouseClicked", eventClass, boolean.class);
        Object result = method.invoke(screen, event, false);
        LOGGER.info("LC2H_UI click " + x + "," + y + " handled=" + result);
    }

    private static void scroll(Screen screen, double x, double y, double amount) throws Exception {
        Method method = screen.getClass().getMethod("mouseScrolled", double.class, double.class, double.class, double.class);
        Object result = method.invoke(screen, x, y, 0.0, amount);
        LOGGER.info("LC2H_UI scroll " + amount + " handled=" + result);
    }

    private static void key(Screen screen, int code) throws Exception {
        Class<?> eventClass = Class.forName("net.minecraft.client.input.KeyEvent");
        Object event = eventClass.getConstructor(int.class, int.class, int.class).newInstance(code, 0, 0);
        Method method = screen.getClass().getMethod("keyPressed", eventClass);
        Object result = method.invoke(screen, event);
        LOGGER.info("LC2H_UI key " + code + " handled=" + result);
    }

    private static int invokeInt(Object target, String field) throws Exception {
        Field f = null;
        Class<?> type = target.getClass();
        while (type != null && f == null) {
            try {
                f = type.getDeclaredField(field);
            } catch (NoSuchFieldException ignored) {
                type = type.getSuperclass();
            }
        }
        if (f == null) {
            throw new NoSuchFieldException(field);
        }
        f.setAccessible(true);
        return f.getInt(target);
    }

    private static Object currentScreen(Minecraft mc) {
        for (String name : new String[] {"screen", "getScreen"}) {
            try {
                Method method = mc.getClass().getMethod(name);
                return method.invoke(mc);
            } catch (ReflectiveOperationException ignored) {
            }
            try {
                Field field = mc.getClass().getField(name);
                return field.get(mc);
            } catch (ReflectiveOperationException ignored) {
            }
        }
        try {
            Object gui = mc.getClass().getField("gui").get(mc);
            for (String name : new String[] {"screen", "getScreen"}) {
                try {
                    return gui.getClass().getMethod(name).invoke(gui);
                } catch (ReflectiveOperationException ignored) {
                }
            }
        } catch (ReflectiveOperationException ignored) {
        }
        return null;
    }

    private static void setScreen(Minecraft mc, Screen screen) throws Exception {
        for (String name : new String[] {"setScreenAndShow", "setScreen"}) {
            try {
                mc.getClass().getMethod(name, Screen.class).invoke(mc, screen);
                return;
            } catch (NoSuchMethodException ignored) {
            }
        }
        Object gui = mc.getClass().getField("gui").get(mc);
        gui.getClass().getMethod("setScreen", Screen.class).invoke(gui, screen);
    }
}
