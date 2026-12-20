package org.admany.lc2h.compat.preview;

import com.seibel.distanthorizons.api.enums.worldGeneration.EDhApiWorldGenerationStep;
import com.seibel.distanthorizons.api.objects.data.DhApiTerrainDataPoint;
import com.seibel.distanthorizons.core.api.internal.SharedApi;
import com.seibel.distanthorizons.core.dataObjects.fullData.sources.FullDataSourceV2;
import com.seibel.distanthorizons.core.level.IDhLevel;
import com.seibel.distanthorizons.core.wrapperInterfaces.block.IBlockStateWrapper;
import com.seibel.distanthorizons.core.wrapperInterfaces.world.ILevelWrapper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.admany.quantified.api.QuantifiedAPI;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

public final class DhPreviewBridge {
    private static final ClassValue<Field> WRAPPERS = new ClassValue<>() {
        @Override protected Field computeValue(Class<?> type) {
            try {
                Field field;
                try { field = type.getDeclaredField("serverLevelWrapper"); }
                catch (NoSuchFieldException missing) { field = type.getDeclaredField("levelWrapper"); }
                field.setAccessible(true);
                return field;
            } catch (ReflectiveOperationException failure) { throw new IllegalStateException(failure); }
        }
    };
    private static final ClassValue<Method> BLOCK_FACTORIES = new ClassValue<>() {
        @Override protected Method computeValue(Class<?> wrapperType) {
            String suffix = DhPreviewBridge.class.getName().contains(".neoforge.") ? "_neoforge" : "_forge";
            try {
                Class<?> type = Class.forName("com.seibel.distanthorizons.common.wrappers.block.BlockStateWrapper" + suffix);
                for (Method method : type.getMethods()) if (method.getName().equals("fromBlockState")
                    && method.getParameterCount() == 2 && method.getParameterTypes()[0] == BlockState.class) return method;
                throw new NoSuchMethodException("DH block wrapper factory");
            } catch (ReflectiveOperationException failure) { throw new IllegalStateException(failure); }
        }
    };

    public static IBlockStateWrapper blockWrapper(BlockState state, ILevelWrapper level) throws ReflectiveOperationException {
        return (IBlockStateWrapper) BLOCK_FACTORIES.get(level.getClass()).invoke(null, state, level);
    }

    private DhPreviewBridge() { }

    public record Surface(ServerLevel level, ILevelWrapper wrapper, IDhLevel dhLevel, long position,
                          int minX, int minZ, int maxX, int maxZ, int stride, boolean seeded) { }

    public static Surface surface(Object generator, Object data, int chunkX, int chunkZ, byte detail) {
        if (!(data instanceof FullDataSourceV2 source)) return null;
        try {
            ILevelWrapper wrapper = (ILevelWrapper) WRAPPERS.get(generator.getClass()).get(generator);
            Object unwrapped = wrapper.getClass().getMethod("getWrappedMcObject").invoke(wrapper);
            if (!(unwrapped instanceof ServerLevel level)) return null;
            var world = SharedApi.getAbstractDhWorld();
            if (world == null) return null;
            IDhLevel dhLevel = world.getLevel(wrapper);
            if (dhLevel == null) return null;
            int stride = 1 << detail, minX = Math.multiplyExact(chunkX, 16), minZ = Math.multiplyExact(chunkZ, 16);
            int span = source.getWidthInDataColumns() * stride;
            return new Surface(level, wrapper, dhLevel, source.getPos(), minX, minZ,
                Math.addExact(minX, span - 1), Math.addExact(minZ, span - 1), stride,
                generator.getClass().getName().startsWith("mobius.seedrenderer."));
        } catch (ReflectiveOperationException failure) { throw new IllegalStateException(failure); }
    }

    public static CompletableFuture<Integer> publish(Surface surface, Map<Long, PreviewColumn> model, BooleanSupplier valid) {
        return publish(surface, model, valid, 0);
    }

    private static CompletableFuture<Integer> publish(Surface surface, Map<Long, PreviewColumn> model,
                                                       BooleanSupplier valid, int attempt) {
        if (!valid.getAsBoolean()) return CompletableFuture.completedFuture(0);
        CompletableFuture<FullDataSourceV2> read = new CompletableFuture<>();
        read.orTimeout(5, TimeUnit.SECONDS);
        surface.dhLevel.getFullDataProvider().getAsync(surface.position).whenComplete((data, failure) -> {
            if (failure != null) read.completeExceptionally(failure);
            else if (!read.complete(data) && data != null) data.close();
        });
        return read.thenCompose(data -> {
            if (data == null || data.isEmpty) {
                if (data != null) data.close();
                if (attempt >= 3 || !valid.getAsBoolean()) return CompletableFuture.completedFuture(0);
                return CompletableFuture.supplyAsync(() -> null,
                    CompletableFuture.delayedExecutor(50L << attempt, TimeUnit.MILLISECONDS))
                    .thenCompose(ignored -> publish(surface, model, valid, attempt + 1));
            }
            AtomicInteger lease = new AtomicInteger();
            CompletableFuture<Patch> work;
            try {
                work = QuantifiedAPI.<Patch>compute("lc2h", "dh-structure-columns")
                    .threadSafe().allowMainThreadRerouting(false).work(() -> {
                        if (!lease.compareAndSet(0, 1)) return new Patch(null, 0);
                        try { return valid.getAsBoolean() ? overlay(surface, data, model) : new Patch(null, 0); }
                        finally { data.close(); lease.set(2); }
                    }).submit();
            } catch (RuntimeException failure) {
                data.close();
                return CompletableFuture.failedFuture(failure);
            }
            return work.whenComplete((patch, failure) -> { if (lease.compareAndSet(0, 2)) data.close(); })
                .thenCompose(patch -> {
                    if (patch.data == null) return CompletableFuture.completedFuture(0);
                    if (!valid.getAsBoolean()) { patch.data.close(); return CompletableFuture.completedFuture(0); }
                    try {
                        return surface.dhLevel.updateDataSourcesAsync(patch.data)
                            .whenComplete((ignored, failure) -> patch.data.close()).thenApply(ignored -> patch.count);
                    } catch (RuntimeException failure) { patch.data.close(); return CompletableFuture.failedFuture(failure); }
                });
        });
    }

    private record Patch(FullDataSourceV2 data, int count) { }

    private static Patch overlay(Surface surface, FullDataSourceV2 source, Map<Long, PreviewColumn> model) {
        Map<Long, PreviewColumn> cells = new HashMap<>();
        int width = source.getWidthInDataColumns();
        for (var entry : model.entrySet()) {
            int worldX = (int) (entry.getKey() >> 32), worldZ = (int) (long) entry.getKey();
            int x = Math.floorDiv(worldX - surface.minX, surface.stride), z = Math.floorDiv(worldZ - surface.minZ, surface.stride);
            if (x < 0 || z < 0 || x >= width || z >= width) continue;
            long key = PreviewColumn.key(x, z);
            PreviewColumn previous = cells.get(key);
            if (previous == null || top(entry.getValue()) > top(previous)) cells.put(key, entry.getValue());
        }
        if (cells.isEmpty()) return new Patch(null, 0);
        FullDataSourceV2 patch = FullDataSourceV2.createEmpty(source.getPos());
        int changed = 0, minY = surface.level.getMinBuildHeight();
        try {
            for (var cell : cells.entrySet()) {
                int x = (int) (cell.getKey() >> 32), z = (int) (long) cell.getKey();
                if (source.columnGenerationSteps.getByte(FullDataSourceV2.relativePosToIndex(x, z))
                    > EDhApiWorldGenerationStep.SURFACE.value) continue;
                List<DhApiTerrainDataPoint> original = source.getApiDataPointColumn(x, z);
                if (original.isEmpty()) continue;
                List<PreviewColumn.Span> terrain = new ArrayList<>(original.size());
                for (int i = 0; i < original.size(); i++) {
                    var point = original.get(i);
                    if (point.topYBlockPos > point.bottomYBlockPos) terrain.add(new PreviewColumn.Span(
                        point.bottomYBlockPos + minY, point.topYBlockPos + minY, -i - 1));
                }
                List<DhApiTerrainDataPoint> output = new ArrayList<>();
                for (PreviewColumn.Span span : PreviewColumn.overlay(terrain, cell.getValue())) {
                    int bottom = Math.max(0, span.bottom() - minY), top = Math.min(surface.level.getHeight(), span.top() - minY);
                    if (top <= bottom) continue;
                    if (span.material() < 0) {
                        var old = original.get(-span.material() - 1);
                        output.add(DhApiTerrainDataPoint.create((byte) 0, old.blockLightLevel, old.skyLightLevel,
                            bottom, top, old.blockStateWrapper, old.biomeWrapper));
                    } else {
                        IBlockStateWrapper block = (IBlockStateWrapper) BLOCK_FACTORIES.get(surface.wrapper.getClass())
                            .invoke(null, Block.stateById(span.material()), surface.wrapper);
                        output.add(DhApiTerrainDataPoint.create((byte) 0, block.getLightEmission(), 15,
                            bottom, top, block, original.get(0).biomeWrapper));
                    }
                }
                var air = com.seibel.distanthorizons.api.DhApi.Delayed.wrapperFactory.getDefaultBlockStateWrapper(
                    "minecraft:air", (com.seibel.distanthorizons.api.interfaces.world.IDhApiLevelWrapper) surface.wrapper);
                org.admany.lc2h.compat.seedgen.DhSeedColumns.completeColumn(output, air);
                patch.setApiDataPointColumn(x, z, EDhApiWorldGenerationStep.SURFACE, output);
                changed++;
            }
            if (changed == 0) { patch.close(); return new Patch(null, 0); }
            return new Patch(patch, changed);
        } catch (ReflectiveOperationException | java.io.IOException | RuntimeException | Error failure) {
            patch.close();
            throw new IllegalStateException("DH structure preview overlay failed", failure);
        }
    }

    private static int top(PreviewColumn column) {
        int top = Integer.MIN_VALUE;
        for (PreviewColumn.Span span : column.spans()) top = Math.max(top, span.top());
        return top;
    }
}
