package org.admany.lc2h.util.spawn;

import mcjty.lostcities.worldgen.lost.cityassets.AssetRegistries;
import mcjty.lostcities.worldgen.lost.cityassets.Building;
import mcjty.lostcities.worldgen.lost.cityassets.BuildingPart;
import mcjty.lostcities.worldgen.lost.cityassets.MultiBuilding;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.CommonLevelAccessor;
import org.admany.lc2h.LC2H;

import java.util.Collections;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

public final class SpawnAssetIndex {
    public enum AssetType {
        BUILDING,
        PART,
        MULTI_BUILDING
    }

    private static volatile Set<String> BUILDING_IDS = Set.of();
    private static volatile Set<String> PART_IDS = Set.of();
    private static volatile Set<String> MULTI_BUILDING_IDS = Set.of();
    private static volatile Map<String, String> BUILDING_ALIASES = Map.of();
    private static volatile Map<String, String> PART_ALIASES = Map.of();
    private static volatile Map<String, String> MULTI_BUILDING_ALIASES = Map.of();
    private static final ConcurrentHashMap<String, Set<String>> VARIANT_CACHE = new ConcurrentHashMap<>(256);
    private static final AtomicBoolean LOADED = new AtomicBoolean(false);

    private SpawnAssetIndex() {
    }

    public static void refresh(CommonLevelAccessor level) {
        if (level == null) {
            return;
        }
        try {
            AssetRegistries.load(level);
        } catch (Throwable t) {
            LC2H.LOGGER.warn("[LC2H] Failed to load Lost Cities registries for spawn asset index", t);
        }
        try {
            AssetRegistries.MULTI_BUILDINGS.loadAll(level);
        } catch (Throwable ignored) {
        }

        Set<String> buildings = new HashSet<>();
        Set<String> parts = new HashSet<>();
        Set<String> multibuildings = new HashSet<>();
        Map<String, String> buildingAliases = new ConcurrentHashMap<>();
        Map<String, String> partAliases = new ConcurrentHashMap<>();
        Map<String, String> multiAliases = new ConcurrentHashMap<>();
        Set<String> buildingAmbiguous = new HashSet<>();
        Set<String> partAmbiguous = new HashSet<>();
        Set<String> multiAmbiguous = new HashSet<>();

        try {
            for (Building building : AssetRegistries.BUILDINGS.getIterable()) {
                ResourceLocation id = building.getId();
                if (id != null) {
                    String idString = id.toString();
                    buildings.add(idString);
                    registerAlias(buildingAliases, buildingAmbiguous, idString, idString);
                    registerAlias(buildingAliases, buildingAmbiguous, id.getPath(), idString);
                }
                String name = building.getName();
                if (name != null && !name.isBlank()) {
                    buildings.add(name);
                    registerAlias(buildingAliases, buildingAmbiguous, name, id != null ? id.toString() : name);
                }
            }
        } catch (Throwable t) {
            LC2H.LOGGER.warn("[LC2H] Failed to enumerate Lost Cities building ids", t);
        }

        try {
            for (BuildingPart part : AssetRegistries.PARTS.getIterable()) {
                ResourceLocation id = part.getId();
                if (id != null) {
                    String idString = id.toString();
                    parts.add(idString);
                    registerAlias(partAliases, partAmbiguous, idString, idString);
                    registerAlias(partAliases, partAmbiguous, id.getPath(), idString);
                }
                String name = part.getName();
                if (name != null && !name.isBlank()) {
                    parts.add(name);
                    registerAlias(partAliases, partAmbiguous, name, id != null ? id.toString() : name);
                }
            }
        } catch (Throwable t) {
            LC2H.LOGGER.warn("[LC2H] Failed to enumerate Lost Cities part ids", t);
        }

        try {
            for (MultiBuilding multi : AssetRegistries.MULTI_BUILDINGS.getIterable()) {
                ResourceLocation id = multi.getId();
                if (id != null) {
                    String idString = id.toString();
                    multibuildings.add(idString);
                    registerAlias(multiAliases, multiAmbiguous, idString, idString);
                    registerAlias(multiAliases, multiAmbiguous, id.getPath(), idString);
                }
                String name = multi.getName();
                if (name != null && !name.isBlank()) {
                    multibuildings.add(name);
                    registerAlias(multiAliases, multiAmbiguous, name, id != null ? id.toString() : name);
                }
            }
        } catch (Throwable t) {
            LC2H.LOGGER.warn("[LC2H] Failed to enumerate Lost Cities multibuilding ids", t);
        }

        BUILDING_IDS = Collections.unmodifiableSet(buildings);
        PART_IDS = Collections.unmodifiableSet(parts);
        MULTI_BUILDING_IDS = Collections.unmodifiableSet(multibuildings);
        BUILDING_ALIASES = Collections.unmodifiableMap(buildingAliases);
        PART_ALIASES = Collections.unmodifiableMap(partAliases);
        MULTI_BUILDING_ALIASES = Collections.unmodifiableMap(multiAliases);
        VARIANT_CACHE.clear();
        LOADED.set(true);

        LC2H.LOGGER.debug(
            "[LC2H] Loaded Lost Cities assets: buildings={}, parts={}, multibuildings={}",
            BUILDING_IDS.size(),
            PART_IDS.size(),
            MULTI_BUILDING_IDS.size()
        );
        logNamespaceSample("deceasedcraft", BUILDING_IDS, "buildings");
    }

    private static void registerAlias(Map<String, String> aliases,
                                      Set<String> ambiguous,
                                      String alias,
                                      String id) {
        if (alias == null || alias.isBlank() || id == null || id.isBlank()) {
            return;
        }
        if (ambiguous.contains(alias)) {
            return;
        }
        String existing = aliases.putIfAbsent(alias, id);
        if (existing != null && !existing.equals(id)) {
            aliases.remove(alias);
            ambiguous.add(alias);
        }
    }

    private static void logNamespaceSample(String namespace, Set<String> known, String label) {
        if (namespace == null || namespace.isBlank() || known.isEmpty()) {
            return;
        }
        java.util.ArrayList<String> sample = new java.util.ArrayList<>();
        for (String id : known) {
            if (id.startsWith(namespace + ":")) {
                sample.add(id);
                if (sample.size() >= 10) {
                    break;
                }
            }
        }
        if (!sample.isEmpty()) {
            LC2H.LOGGER.debug(
                "[LC2H] Sample {} for namespace {}: {}",
                label,
                namespace,
                sample
            );
        }
    }

}
