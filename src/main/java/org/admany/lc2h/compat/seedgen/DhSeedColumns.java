package org.admany.lc2h.compat.seedgen;

import com.seibel.distanthorizons.api.DhApi;
import com.seibel.distanthorizons.api.interfaces.world.IDhApiLevelWrapper;
import com.seibel.distanthorizons.api.objects.data.IDhApiFullDataSource;
import com.seibel.distanthorizons.api.objects.data.DhApiTerrainDataPoint;
import org.admany.lc2h.compat.preview.PreviewColumn;
import java.lang.reflect.Field;
import java.util.ArrayList;

public final class DhSeedColumns {
    private static final ClassValue<Field> WRAPPER = new ClassValue<>() {
        @Override protected Field computeValue(Class<?> type) {
            try { Field field = type.getDeclaredField("levelWrapper"); field.setAccessible(true); return field; }
            catch (ReflectiveOperationException failure) { throw new IllegalStateException(failure); }
        }
    };
    private DhSeedColumns() { }
    public static void overlay(Object generator, Object data, int chunkX, int chunkZ, byte detail) {
        if (!(generator instanceof SeedBound bound) || bound.lc2h$seedContext() == null
            || !(data instanceof IDhApiFullDataSource source) || detail < 0 || detail > 6) return;
        var context = bound.lc2h$seedContext();
        var level = context.level();
        if (level == null) return;
        try {
            if (Boolean.getBoolean("lc2h.dev.seedTreeProbe")) org.admany.lc2h.dev.diagnostics.SeedTreeProbe.inspect("before-city-overlay", source);
            var wrapper = (IDhApiLevelWrapper) WRAPPER.get(generator.getClass()).get(generator);
            var materials = new java.util.HashMap<Integer, com.seibel.distanthorizons.core.wrapperInterfaces.block.IBlockStateWrapper>();
            var air = DhApi.Delayed.wrapperFactory.getDefaultBlockStateWrapper("minecraft:air", wrapper);
            int stride = 1 << detail, minY = level.getMinBuildHeight();
            int width = source.getWidthInDataColumns();
            for (int z = 0; z < width; z++) for (int x = 0; x < width; x++) {
                var city = context.city((chunkX << 4) + x * stride + stride / 2,
                    (chunkZ << 4) + z * stride + stride / 2, stride);
                if (city == null) continue;
                var old = source.getApiDataPointColumn(x, z);
                if (old.isEmpty()) continue;
                var terrain = new ArrayList<PreviewColumn.Span>(old.size());
                for (int i = 0; i < old.size(); i++) {
                    var point = old.get(i);
                    if (point.topYBlockPos > point.bottomYBlockPos) terrain.add(new PreviewColumn.Span(
                        point.bottomYBlockPos + minY, point.topYBlockPos + minY, -i - 1));
                }
                var output = new ArrayList<DhApiTerrainDataPoint>();
                for (var span : PreviewColumn.overlay(terrain, city)) {
                    int bottom = Math.max(0, span.bottom() - minY), top = Math.min(level.getHeight(), span.top() - minY);
                    if (top <= bottom) continue;
                    var previous = old.get(span.material() < 0 ? -span.material() - 1 : 0);
                    var material = span.material() < 0 ? previous.blockStateWrapper : materials.get(span.material());
                    if (material == null) {
                        var resolved = org.admany.lc2h.compat.preview.DhPreviewBridge.blockWrapper(
                            net.minecraft.world.level.block.Block.stateById(span.material()),
                            (com.seibel.distanthorizons.core.wrapperInterfaces.world.ILevelWrapper) wrapper);
                        materials.put(span.material(), resolved);
                        material = resolved;
                    }
                    output.add(DhApiTerrainDataPoint.create((byte) 0,
                        span.material() < 0 ? previous.blockLightLevel : 0,
                        span.material() < 0 ? previous.skyLightLevel : 15, bottom, top,
                        material, previous.biomeWrapper));
                }
                completeColumn(output, air);
                source.setApiDataPointColumn(x, z, output);
                SeedGenerationCompat.appliedColumn();
            }
            if (Boolean.getBoolean("lc2h.dev.seedTreeProbe")) org.admany.lc2h.dev.diagnostics.SeedTreeProbe.inspect("after-city-overlay", source);
        } catch (ReflectiveOperationException | java.io.IOException failure) {
            throw new IllegalStateException("SeedGen city column overlay failed", failure);
        }
    }
    public static void completeColumn(java.util.List<DhApiTerrainDataPoint> points,
                                     com.seibel.distanthorizons.api.interfaces.block.IDhApiBlockStateWrapper air) {
        points.sort(java.util.Comparator.comparingInt(point -> point.bottomYBlockPos));
        var gaps = new ArrayList<DhApiTerrainDataPoint>();
        for (int i = 1; i < points.size(); i++) {
            var below = points.get(i - 1);
            var above = points.get(i);
            if (below.topYBlockPos < above.bottomYBlockPos) gaps.add(DhApiTerrainDataPoint.create(
                (byte) 0, 0, 15, below.topYBlockPos, above.bottomYBlockPos, air, above.biomeWrapper));
        }
        points.addAll(gaps);
        points.sort(java.util.Comparator.comparingInt((DhApiTerrainDataPoint point) -> point.bottomYBlockPos).reversed());
    }
}
