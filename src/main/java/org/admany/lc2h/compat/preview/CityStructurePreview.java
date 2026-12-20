package org.admany.lc2h.compat.preview;

import mcjty.lostcities.worldgen.lost.BuildingInfo;
import mcjty.lostcities.worldgen.lost.cityassets.BuildingPart;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import org.admany.lc2h.compat.DHCompat;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;

public final class CityStructurePreview implements StructurePreviewProvider {
    private static final Map<ServerLevel, Map<Long, Cell>> CELLS = new ConcurrentHashMap<>();
    private static final ConcurrentLinkedQueue<Entry> ORDER = new ConcurrentLinkedQueue<>();
    private final ServerLevel level;

    public CityStructurePreview(ServerLevel level) { this.level = level; }

    public static void capture(BuildingInfo info) {
        if ((!DHCompat.isLoaded() && !org.admany.lc2h.compat.seedgen.SeedGenerationCompat.present()) || !((Object) info.provider.getWorld() instanceof WorldGenLevel world)) return;
        ServerLevel level = world.getLevel();
        Map<Long, Cell> cells = CELLS.computeIfAbsent(level, ignored -> new ConcurrentHashMap<>());
        long key = PreviewColumn.key(info.coord.chunkX(), info.coord.chunkZ());
        BuildingPart[] floors = info.floorTypes == null ? new BuildingPart[0] : info.floorTypes.clone();
        Map<Character, Integer> materials = new java.util.HashMap<>();
        if (info.isCity) {
            var palette = info.getCompiledPalette();
            for (char symbol : palette.getCharacters()) {
                var state = palette.get(symbol, new java.util.Random(level.getSeed()
                    ^ (long) info.coord.chunkX() * 341873128712L ^ (long) info.coord.chunkZ() * 132897987541L ^ symbol));
                if (state != null) materials.put(symbol, Block.getId(state));
            }
        }
        Cell cell = new Cell(info.isCity, info.hasBuilding, info.getCityGroundLevel(), info.cellars, floors, Map.copyOf(materials), info.isCity ? materials.getOrDefault(info.getCityStyle().getStreetBlock(), -1) : -1);
        Cell previous = cells.put(key, cell);
        if (previous == null) ORDER.add(new Entry(level, key));
        if (previous == null || previous.city != cell.city || previous.building != cell.building
            || previous.ground != cell.ground || previous.cellars != cell.cellars
            || !java.util.Arrays.equals(previous.floors, cell.floors) || !previous.materials.equals(cell.materials))
        {
            if (DHCompat.isLoaded()) DhStructurePreview.cityPlanChanged(level, info.coord.chunkX(), info.coord.chunkZ());
            org.admany.lc2h.compat.seedgen.VoxyPreviewRefresh.cityPlanChanged(level, info.coord.chunkX(), info.coord.chunkZ());
        }
        while (cells.size() > 4096) {
            Entry oldest = ORDER.poll();
            if (oldest == null) break;
            Map<Long, Cell> owner = CELLS.get(oldest.level);
            if (owner != null) owner.remove(oldest.key);
        }
    }

    public static void clear() { CELLS.clear(); ORDER.clear(); org.admany.lc2h.compat.seedgen.VoxyPreviewRefresh.clear(); }

    @Override public Map<Long, PreviewColumn> build(Request request) {
        PreviewGeometry geometry = new PreviewGeometry(32768);
        Map<Long, Cell> known = CELLS.getOrDefault(level, Map.of());
        int chunkCount = (Math.floorDiv(request.maxX(), 16) - Math.floorDiv(request.minX(), 16) + 1)
            * (Math.floorDiv(request.maxZ(), 16) - Math.floorDiv(request.minZ(), 16) + 1);
        if (chunkCount > 4096) return Map.of();
        for (int cz = Math.floorDiv(request.minZ(), 16); cz <= Math.floorDiv(request.maxZ(), 16); cz++) {
            for (int cx = Math.floorDiv(request.minX(), 16); cx <= Math.floorDiv(request.maxX(), 16); cx++) {
                if (request.expired()) return geometry.freeze();
                Cell cell = known.get(PreviewColumn.key(cx, cz));
                if (cell != null) {
                    if (!cell.city) continue;
                    if (!cell.building) {
                        if (cell.street >= 0) {
                            for (int z = Math.max(request.minZ(), cz << 4); z <= Math.min(request.maxZ(), (cz << 4) + 15); z++) {
                                for (int x = Math.max(request.minX(), cx << 4); x <= Math.min(request.maxX(), (cx << 4) + 15); x++) {
                                    geometry.add(x, z, level.getMinBuildHeight(), cell.ground + 1, cell.street, cell.ground);
                                }
                            }
                        }
                        continue;
                    }
                    PreviewGeometry cellGeometry = new PreviewGeometry(256);
                    for (int floor = Math.max(0, cell.cellars); floor < cell.floors.length; floor++) {
                        BuildingPart part = cell.floors[floor];
                        if (part == null) continue;
                        int base = cell.ground + (floor - cell.cellars) * 6;
                        for (int z = Math.max(0, request.minZ() - (cz << 4)); z < Math.min(Math.min(16, part.getZSize()), request.maxZ() - (cz << 4) + 1); z++)
                            for (int x = Math.max(0, request.minX() - (cx << 4)); x < Math.min(Math.min(16, part.getXSize()), request.maxX() - (cx << 4) + 1); x++) {
                            int run = -1, runMaterial = -1;
                            for (int y = 0; y <= part.getSliceCount(); y++) {
                                Character symbol = y == part.getSliceCount() ? null : part.getPaletteChar(x, y, z);
                                int resolved = symbol == null ? -1 : cell.materials.getOrDefault(symbol, -1);
                                boolean solid = resolved >= 0 && !Block.stateById(resolved).isAir();
                                if (run >= 0 && (!solid || resolved != runMaterial)) {
                                    cellGeometry.add((cx << 4) + x, (cz << 4) + z, base + run, base + y, runMaterial, cell.ground);
                                    run = -1;
                                }
                                if (solid && run < 0) { run = y; runMaterial = resolved; }
                            }
                        }
                    }
                    if (request.expired()) return geometry.freeze();
                    geometry.merge(cellGeometry.freeze());
                    continue;
                }
            }
        }
        return geometry.freeze();
    }

    public static PreviewColumn column(ServerLevel level, int x, int z) {
        Map<Long, Cell> cells = CELLS.get(level);
        if (cells == null) return null;
        Cell cell = cells.get(PreviewColumn.key(Math.floorDiv(x, 16), Math.floorDiv(z, 16)));
        if (cell == null || !cell.city) return null;
        if (!cell.building) return cell.street < 0 ? null : new PreviewColumn(cell.ground,
            java.util.List.of(new PreviewColumn.Span(level.getMinBuildHeight(), cell.ground + 1, cell.street)));
        var request = new StructurePreviewProvider.Request(level.getSeed(), level.dimension().location().toString(),
            x, z, x, z, System.nanoTime() + java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(10));
        return new CityStructurePreview(level).build(request).get(PreviewColumn.key(x, z));
    }
    public static String probe(ServerLevel level) {
        var cells = CELLS.getOrDefault(level, Map.of());
        int checked = 0, buildings = 0, streets = 0, collisions = 0;
        java.util.Set<Integer> materials = new java.util.HashSet<>();
        for (var entry : cells.entrySet()) {
            if (checked >= 512) break;
            Cell cell = entry.getValue();
            int cx = (int) (entry.getKey() >> 32), cz = (int) (long) entry.getKey();
            for (int d : new int[]{2, 8, 13}) {
                PreviewColumn col = column(level, (cx << 4) + d, (cz << 4) + d);
                if (!cell.city && col != null) throw new IllegalStateException("Preview outside confirmed city");
                if (col != null) for (var span : col.spans()) {
                    if (!cell.materials.containsValue(span.material())) throw new IllegalStateException("Invented preview material");
                    materials.add(span.material());
                }
            }
            if (cell.city) {
                if (cell.building) buildings++; else streets++;
                var owner = new org.admany.lc2h.compat.seedgen.SeedBound() {
                    private org.admany.lc2h.compat.seedgen.SeedGenerationCompat.Context context;
                    public org.admany.lc2h.compat.seedgen.SeedGenerationCompat.Context lc2h$seedContext() { return context; }
                    public void lc2h$seedContext(org.admany.lc2h.compat.seedgen.SeedGenerationCompat.Context value) { context = value; }
                };
                org.admany.lc2h.compat.seedgen.SeedGenerationCompat.bindLevel(owner, level);
                org.admany.lc2h.compat.seedgen.SeedGenerationCompat.enter(owner);
                var crossing = new java.util.ArrayList<>(java.util.List.of(new ProbeFootprint(
                    (cx << 4) - 32, cz << 4, (cx << 4) + 15, (cz << 4) + 15)));
                try { org.admany.lc2h.compat.seedgen.SeedStructureFilter.filter(crossing); }
                finally { org.admany.lc2h.compat.seedgen.SeedGenerationCompat.leave(); }
                if (!crossing.isEmpty()) throw new IllegalStateException("Structure starting outside city escaped the full-footprint guard");
                collisions++;
            }
            checked++;
        }
        if (checked == 0) throw new IllegalStateException("No captured plans to verify");
        if (column(level, 16000000, 16000000) != null) throw new IllegalStateException("Unknown building was invented");
        return "CITY_PREVIEW_PROBE_PASS checkedPlans=" + checked + " buildings=" + buildings + " streets=" + streets
            + " materials=" + materials.size() + " collisionBoundaryCases=" + collisions + " unknownBuildingAbsent=true";
    }
    public record ProbeFootprint(int minX, int minZ, int maxX, int maxZ) { }
    private record Cell(boolean city, boolean building, int ground, int cellars, BuildingPart[] floors, Map<Character, Integer> materials, int street) { }
    private record Entry(ServerLevel level, long key) { }
}
