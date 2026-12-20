package org.admany.lc2h.compat.seedgen;

import net.minecraft.core.Holder;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.admany.lc2h.compat.preview.PreviewColumn;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.util.ArrayList;

public final class VoxySeedColumns {
    private static final ClassValue<Access> ACCESS = new ClassValue<>() {
        @Override protected Access computeValue(Class<?> type) {
            try {
                var lookup = MethodHandles.publicLookup();
                return new Access(lookup.unreflect(type.getMethod("count")),
                    lookup.unreflect(type.getMethod("bottom", int.class)), lookup.unreflect(type.getMethod("top", int.class)),
                    lookup.unreflect(type.getMethod("state", int.class)), lookup.unreflect(type.getMethod("biome", int.class)),
                    lookup.unreflect(type.getMethod("light", int.class)), lookup.unreflect(type.getMethod("clear")),
                    lookup.unreflect(type.getMethod("add", int.class, int.class, BlockState.class, Holder.class, int.class, int.class)));
            } catch (ReflectiveOperationException failure) { throw new IllegalStateException(failure); }
        }
    };
    private static final ClassValue<MethodHandle> SINKS = new ClassValue<>() {
        @Override protected MethodHandle computeValue(Class<?> type) {
            try {
                Class<?> sink = Class.forName("mobius.voxyseedgen.terrain.SeedTerrain$ColumnSink", false, type.getClassLoader());
                Class<?> spans = Class.forName("mobius.voxyseedgen.terrain.ColumnSpans", false, type.getClassLoader());
                return MethodHandles.publicLookup().unreflect(sink.getMethod("column", int.class, int.class, int.class, spans));
            } catch (ReflectiveOperationException failure) { throw new IllegalStateException(failure); }
        }
    };

    private VoxySeedColumns() { }

    public static void write(Object sink, Object spans, int x, int z, int stride) {
        overlay(spans, x, z, stride);
        try { SINKS.get(sink.getClass()).invoke(sink, x, z, stride, spans); }
        catch (Throwable failure) {
            if (failure instanceof Error error) throw error;
            throw new IllegalStateException("Voxy column publication failed", failure);
        }
    }
    public static void overlay(Object spans, int x, int z, int stride) {
        var level = SeedGenerationCompat.currentLevel();
        if (level == null || spans == null || !org.admany.lc2h.config.ConfigManager.CITY_BLEND_ENABLED) return;
        var city = org.admany.lc2h.compat.preview.CityStructurePreview.column(level, x, z);
        if (city == null) return;
        overlay(spans, city, level.getMinBuildHeight());
    }

    public static void overlay(Object spans, PreviewColumn city, int minY) {
        Access access = ACCESS.get(spans.getClass());
        try {
            int count = (int) access.count.invoke(spans);
            if (count == 0) return;
            var base = new ArrayList<PreviewColumn.Span>(count);
            BlockState[] states = new BlockState[count];
            Object[] biomes = new Object[count];
            int[] light = new int[count];
            for (int i = 0; i < count; i++) {
                int bottom = (int) access.bottom.invoke(spans, i), top = (int) access.top.invoke(spans, i);
                states[i] = (BlockState) access.state.invoke(spans, i);
                biomes[i] = access.biome.invoke(spans, i);
                light[i] = (int) access.light.invoke(spans, i);
                if (top > bottom) base.add(new PreviewColumn.Span(bottom + minY, top + minY, -i - 1));
            }
            var output = PreviewColumn.overlay(base, city);
            access.clear.invoke(spans);
            int cursor = output.isEmpty() ? 0 : output.get(0).bottom();
            for (var span : output) {
                if (span.bottom() > cursor) {
                    access.add.invoke(spans, cursor - minY, span.bottom() - minY,
                        Blocks.AIR.defaultBlockState(), biomes[0], 0, 15);
                }
                int index = span.material() < 0 ? -span.material() - 1 : 0;
                access.add.invoke(spans, span.bottom() - minY, span.top() - minY,
                    span.material() < 0 ? states[index] : Block.stateById(span.material()), biomes[index],
                    span.material() < 0 ? light[index] >>> 4 & 15 : 0,
                    span.material() < 0 ? light[index] & 15 : 15);
                cursor = span.top();
            }
            SeedGenerationCompat.appliedColumn();
        } catch (Throwable failure) {
            if (failure instanceof VirtualMachineError fatal) throw fatal;
            if (failure instanceof ThreadDeath death) throw death;
            throw new IllegalStateException("Voxy SeedGen city column overlay failed", failure);
        }
    }
    private record Access(MethodHandle count, MethodHandle bottom, MethodHandle top, MethodHandle state,
                          MethodHandle biome, MethodHandle light, MethodHandle clear, MethodHandle add) { }
}
