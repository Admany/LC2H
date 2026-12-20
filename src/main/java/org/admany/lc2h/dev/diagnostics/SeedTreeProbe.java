package org.admany.lc2h.dev.diagnostics;

import net.minecraft.server.level.ServerLevel;
import org.admany.lc2h.LC2H;
import com.seibel.distanthorizons.api.objects.data.IDhApiFullDataSource;
import com.seibel.distanthorizons.core.dataObjects.fullData.sources.FullDataSourceV2;
import com.seibel.distanthorizons.core.pos.DhSectionPos;
import java.lang.reflect.Method;
import java.util.function.Consumer;

public final class SeedTreeProbe {
    private SeedTreeProbe() { }
    private static final java.util.concurrent.atomic.AtomicBoolean ACTIVE = new java.util.concurrent.atomic.AtomicBoolean();
    public static long inspect(String stage, IDhApiFullDataSource source) {
        long leaves = 0, logs = 0, bare = 0;
        int width = source.getWidthInDataColumns();
        for (int z = 0; z < width; z++) for (int x = 0; x < width; x++) {
            boolean l = false, trunk = false;
            for (var point : source.getApiDataPointColumn(x, z)) {
                String id = point.blockStateWrapper.getSerialString();
                if (id.contains("leaves")) { leaves += point.topYBlockPos - point.bottomYBlockPos; l = true; }
                if (id.contains("log") || id.contains("wood")) { logs += point.topYBlockPos - point.bottomYBlockPos; trunk = true; }
            }
            if (trunk && !l) bare++;
        }
        LC2H.LOGGER.warn("SEED_TREE_PROBE stage={} leafBlocks={} logBlocks={} bareColumns={}", stage, leaves, logs, bare);
        return leaves;
    }
    public static void run(ServerLevel level) throws Exception {
        String suffix = SeedTreeProbe.class.getName().contains(".neoforge.") ? "_neoforge" : "_forge";
        Class<?> wrapperType = Class.forName("com.seibel.distanthorizons.common.wrappers.world.ServerLevelWrapper" + suffix);
        Object wrapper = wrapperType.getMethod("getWrapper", ServerLevel.class).invoke(null, level);
        Class<?> type = Class.forName("mobius.seedrenderer.dh.SeedWorldGenerator");
        Method factory = java.util.Arrays.stream(type.getMethods()).filter(m -> m.getName().equals("createOrNull")
            && m.getParameterCount() == 2 && m.getParameterTypes()[1] == ServerLevel.class).findFirst().orElseThrow();
        Object generator = factory.invoke(null, wrapper, level);
        if (generator == null) throw new IllegalStateException("SeedGen generator unavailable");
        Method generate = java.util.Arrays.stream(type.getDeclaredMethods()).filter(m -> m.getName().equals("generate")).findFirst().orElseThrow();
        generate.setAccessible(true);
        for (int z = 2; z <= 4; z++) for (int x = -5; x <= -3; x++) {
            try (FullDataSourceV2 source = FullDataSourceV2.createEmpty(DhSectionPos.encode((byte) 6, x, z))) {
                source.setRunApiSetterValidation(true);
                String label = "final:" + x + "," + z;
                Consumer<IDhApiFullDataSource> consumer = data -> inspect(label, data);
                generate.invoke(generator, x * 4, z * 4, x, z, (byte) 0, source, consumer);
                long expected = inspect("before-storage:" + x + "," + z, source);
                try (var encoded = com.seibel.distanthorizons.core.sql.dto.FullDataSourceV2DTO.CreateFromDataSource(source,
                        com.seibel.distanthorizons.api.enums.config.EDhApiDataCompressionMode.LZ4);
                     var decoded = encoded.createDataSource(
                         (com.seibel.distanthorizons.core.wrapperInterfaces.world.ILevelWrapper) wrapper, null)) {
                    if (inspect("serialization-roundtrip:" + x + "," + z, decoded) != expected)
                        throw new IllegalStateException("Foliage changed in isolated DH serialization");
                }
                var dhLevel = com.seibel.distanthorizons.core.api.internal.SharedApi.getAbstractDhWorld().getLevel(
                    (com.seibel.distanthorizons.core.wrapperInterfaces.world.ILevelWrapper) wrapper);
                dhLevel.updateDataSourcesAsync(source).orTimeout(20, java.util.concurrent.TimeUnit.SECONDS).join();
                try (var stored = dhLevel.getFullDataProvider().get(source.getPos())) {
                    if (stored == null) throw new IllegalStateException("DH storage missing at " + x + "," + z);
                    long actual = inspect("stored:" + x + "," + z, stored);
                    int upgrades = 0;
                    for (int cz = 0; cz < stored.getWidthInDataColumns(); cz++) for (int cx = 0; cx < stored.getWidthInDataColumns(); cx++) {
                        int index = FullDataSourceV2.relativePosToIndex(cx, cz);
                        if (stored.columnGenerationSteps.getByte(index) > source.columnGenerationSteps.getByte(index)) upgrades++;
                        var normalized = new java.util.ArrayList<com.seibel.distanthorizons.api.objects.data.DhApiTerrainDataPoint>();
                        for (var point : stored.getApiDataPointColumn(cx, cz)) normalized.add(
                            com.seibel.distanthorizons.api.objects.data.DhApiTerrainDataPoint.create((byte) 0,
                                point.blockLightLevel, point.skyLightLevel, point.bottomYBlockPos, point.topYBlockPos,
                                point.blockStateWrapper, point.biomeWrapper));
                        com.seibel.distanthorizons.core.dataObjects.transformers.LodDataBuilder.validateOrThrowApiDataColumn(normalized);
                    }
                    LC2H.LOGGER.warn("SEED_TREE_STORAGE upgradedColumns={} leafDelta={}", upgrades, actual - expected);
                }
            }
        }
        LC2H.LOGGER.warn(org.admany.lc2h.compat.preview.CityStructurePreview.probe(level));
        LC2H.LOGGER.warn("SEED_TREE_PROBE_COMPLETE {}", org.admany.lc2h.compat.seedgen.SeedGenerationCompat.diagnostics());
    }
}
