package org.admany.lc2h.compat.seedgen;

import net.minecraft.server.level.ServerLevel;
import org.admany.lc2h.compat.DhRoughTerrainPreview;
import org.admany.lc2h.compat.preview.PreviewColumn;
import org.admany.lc2h.config.ConfigManager;
import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.LongAdder;

public final class SeedGenerationCompat {
    private static final AtomicLong EPOCH = new AtomicLong();
    private static final ThreadLocal<Context> CURRENT = new ThreadLocal<>();
    private static final LongAdder HEIGHTS = new LongAdder(), CHANGED = new LongAdder(), COLUMNS = new LongAdder();
    private static final LongAdder SYNTHETIC_TREES = new LongAdder();
    private static final ClassValue<Method> LEVEL_ACCESS = new ClassValue<>() {
        @Override protected Method computeValue(Class<?> type) {
            try { return type.getMethod("level"); }
            catch (ReflectiveOperationException failure) { throw new IllegalStateException(failure); }
        }
    };
    private SeedGenerationCompat() { }

    public static boolean present() {
        var mods = net.minecraftforge.fml.ModList.get();
        return mods != null && (mods.isLoaded("seedrenderer") || mods.isLoaded("voxyseedgen"));
    }

    public static void bind(Object value, Context context) {
        if (value instanceof SeedBound bound) bound.lc2h$seedContext(context);
    }
    public static void bindLevel(Object value, ServerLevel level) {
        bind(value, level == null ? null : new Context(level));
    }
    public static void bindBasis(Object value, Object basis) {
        if (value == null || basis == null) return;
        try { bindLevel(value, (ServerLevel) LEVEL_ACCESS.get(basis.getClass()).invoke(basis)); }
        catch (ReflectiveOperationException failure) { throw new IllegalStateException("SeedGen world binding failed", failure); }
    }
    public static void clear() { EPOCH.incrementAndGet(); }
    public static void enter(Object owner) {
        CURRENT.set(owner instanceof SeedBound bound ? bound.lc2h$seedContext() : null);
    }
    public static void leave() { CURRENT.remove(); }
    public static ServerLevel currentLevel() {
        Context context = CURRENT.get();
        return context == null ? null : context.level();
    }
    public static int height(int x, int z, int natural) {
        Context context = CURRENT.get();
        return context == null ? natural : context.height(x, z, natural);
    }
    public static void appliedColumn() { COLUMNS.increment(); }
    public static boolean isSyntheticWorld(Object world) {
        if (world == null || !Proxy.isProxyClass(world.getClass())) return false;
        String name = Proxy.getInvocationHandler(world).getClass().getName();
        return name.equals("mobius.seedrenderer.dh.TreeGrower$StandIn")
            || name.equals("mobius.voxyseedgen.terrain.TreeGrower$StandIn");
    }
    public static void syntheticTree() { SYNTHETIC_TREES.increment(); }
    public static String diagnostics() {
        return "seedgenCompat=" + present() + ", seedgenHeights=" + HEIGHTS.sum()
            + ", seedgenHeightChanges=" + CHANGED.sum() + ", seedgenCityColumns=" + COLUMNS.sum()
            + ", seedgenSyntheticTrees=" + SYNTHETIC_TREES.sum()
            + ", seedgenRejectedStructures=" + SeedStructureFilter.rejected();
    }

    public static final class Context {
        private final WeakReference<ServerLevel> owner;
        private final long epoch = EPOCH.get();
        Context(ServerLevel level) { owner = new WeakReference<>(level); }
        public ServerLevel level() { return epoch == EPOCH.get() ? owner.get() : null; }
        public int height(int x, int z, int natural) {
            ServerLevel level = level();
            if (level == null) return natural;
            HEIGHTS.increment();
            int result = DhRoughTerrainPreview.adjust(level, x, z, natural);
            if (result != natural) CHANGED.increment();
            return result;
        }
        public PreviewColumn city(int x, int z, int stride) {
            ServerLevel level = level();
            if (level == null || !ConfigManager.CITY_BLEND_ENABLED) return null;
            return org.admany.lc2h.compat.preview.CityStructurePreview.column(level, x, z);
        }
    }
}
