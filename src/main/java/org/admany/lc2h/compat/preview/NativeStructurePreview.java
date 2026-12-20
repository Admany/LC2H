package org.admany.lc2h.compat.preview;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.levelgen.LegacyRandomSource;
import net.minecraft.world.level.levelgen.WorldgenRandom;
import net.minecraft.world.level.levelgen.structure.*;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.minecraft.world.level.levelgen.structure.pools.SinglePoolElement;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import org.admany.lc2h.compat.DhRoughTerrainPreview;
import org.admany.lc2h.mixin.accessor.minecraft.SinglePoolPreviewAccessor;
import org.admany.lc2h.mixin.accessor.minecraft.StructureTemplatePreviewAccessor;
import java.util.*;

public final class NativeStructurePreview implements StructurePreviewProvider {
    private static final java.util.concurrent.atomic.LongAdder PLANNED = new java.util.concurrent.atomic.LongAdder();
    private static final java.util.concurrent.atomic.LongAdder BAKED = new java.util.concurrent.atomic.LongAdder();
    private static final java.util.concurrent.atomic.LongAdder UNSUPPORTED = new java.util.concurrent.atomic.LongAdder();
    private final ServerLevel level;
    private final List<Holder<StructureSet>> sets;
    private final Map<StartKey, StructureStart> starts = new LinkedHashMap<>();
    private final Map<StructureTemplate, Map<Long, PreviewColumn>> templates = new IdentityHashMap<>();
    private int retainedPieces;
    private long retainedTemplateBytes;
    private boolean complete;
    public boolean complete() { return complete; }

    public static String diagnostics() {
        return "nativePreviewStarts=" + PLANNED.sum() + ", nativePreviewTemplates=" + BAKED.sum()
            + ", nativePreviewUnsupported=" + UNSUPPORTED.sum();
    }

    public NativeStructurePreview(ServerLevel level) {
        this.level = level;
        sets = List.copyOf(level.getChunkSource().getGeneratorState().possibleStructureSets());
    }

    @Override public Map<Long, PreviewColumn> build(Request request) {
        complete = true;
        PreviewGeometry geometry = new PreviewGeometry(32768);
        var source = level.getChunkSource();
        var state = source.getGeneratorState();
        int generated = 0;
        for (Holder<StructureSet> holder : sets) {
            if (request.expired()) { complete = false; break; }
            StructureSet set = holder.value();
            if (!(set.placement() instanceof RandomSpreadStructurePlacement placement)) continue;
            int spacing = placement.spacing();
            int minRX = Math.floorDiv(Math.floorDiv(request.minX() - 128, 16), spacing);
            int maxRX = Math.floorDiv(Math.floorDiv(request.maxX() + 128, 16), spacing);
            int minRZ = Math.floorDiv(Math.floorDiv(request.minZ() - 128, 16), spacing);
            int maxRZ = Math.floorDiv(Math.floorDiv(request.maxZ() + 128, 16), spacing);
            if ((long) (maxRX - minRX + 1) * (maxRZ - minRZ + 1) > 256) continue;
            for (int rz = minRZ; rz <= maxRZ; rz++) for (int rx = minRX; rx <= maxRX; rx++) {
                if (request.expired()) { complete = false; return geometry.freeze(); }
                ChunkPos pos = placement.getPotentialStructureChunk(request.seed(), rx * spacing, rz * spacing);
                if (!placement.isStructureChunk(state, pos.x, pos.z)) continue;
                var city = DhRoughTerrainPreview.estimateCity(level, pos.x, pos.z);
                if (city != null && city.city()) continue;
                StartKey key = new StartKey(holder, pos.toLong());
                StructureStart start = starts.get(key);
                if (start == null) {
                    if (generated >= 2) { complete = false; continue; }
                    generated++;
                    start = plan(set, pos);
                    starts.put(key, start);
                    retainedPieces += start.getPieces().size();
                    while (starts.size() > 64 || retainedPieces > 8192) {
                        StructureStart removed = starts.remove(starts.keySet().iterator().next());
                        retainedPieces -= removed.getPieces().size();
                    }
                }
                if (!start.isValid()) continue;
                var provider = org.admany.lc2h.util.server.DimensionInfoAccessor.getForLevel(level);
                var decision = org.admany.lc2h.worldgen.lostcities.CityStructureProtection.inspectStructureBox(
                    provider, level.dimension(), start.getBoundingBox(),
                    org.admany.lc2h.config.ConfigManager.CITY_STRUCTURE_REJECTION_BUFFER_CHUNKS);
                if (decision.reject()) continue;
                if (!decision.complete()) { complete = false; continue; }
                PreviewGeometry structureGeometry = new PreviewGeometry(32768);
                boolean representable = true;
                for (StructurePiece piece : start.getPieces()) {
                    if (request.expired()) { complete = false; return geometry.freeze(); }
                    BoundingBox box = piece.getBoundingBox();
                    if (box.maxX() < request.minX() || box.minX() > request.maxX()
                        || box.maxZ() < request.minZ() || box.minZ() > request.maxZ()) continue;
                    if (piece instanceof PoolElementStructurePiece pooled && pooled.getElement() instanceof SinglePoolElement single) {
                        StructureTemplate template = ((SinglePoolPreviewAccessor) single).lc2h$previewTemplate()
                            .map(id -> level.getServer().getStructureManager().getOrCreate(id), value -> value);
                        addTemplate(structureGeometry, template, pooled.getPosition(), pooled.getRotation(), Mirror.NONE, BlockPos.ZERO, request);
                    } else if (piece instanceof TemplateStructurePiece templated) {
                        var settings = templated.placeSettings();
                        addTemplate(structureGeometry, templated.template(), templated.templatePosition(), settings.getRotation(),
                            settings.getMirror(), settings.getRotationPivot(), request);
                    } else {
                        UNSUPPORTED.increment();
                        representable = false;
                    }
                }
                if (representable && !request.expired()) geometry.merge(structureGeometry.freeze());
                else if (request.expired()) complete = false;
            }
        }
        return geometry.freeze();
    }

    private StructureStart plan(StructureSet set, ChunkPos pos) {
        List<StructureSet.StructureSelectionEntry> choices = new ArrayList<>(set.structures());
        WorldgenRandom random = new WorldgenRandom(new LegacyRandomSource(0));
        random.setLargeFeatureSeed(level.getSeed(), pos.x, pos.z);
        while (!choices.isEmpty()) {
            int weight = choices.stream().mapToInt(StructureSet.StructureSelectionEntry::weight).sum();
            if (weight <= 0) break;
            int selected = random.nextInt(weight), index = 0;
            while (index + 1 < choices.size() && (selected -= choices.get(index).weight()) >= 0) index++;
            Structure structure = choices.remove(index).structure().value();
            if (!structure.getClass().getName().startsWith("net.minecraft.")) {
                UNSUPPORTED.increment();
                return StructureStart.INVALID_START;
            }
            StructureStart start = structure.generate(level.registryAccess(), level.getChunkSource().getGenerator(),
                level.getChunkSource().getGenerator().getBiomeSource(), level.getChunkSource().randomState(),
                level.getServer().getStructureManager(), level.getSeed(), pos, 0, level, structure.biomes()::contains);
            if (start.isValid()) { PLANNED.increment(); return start; }
        }
        return StructureStart.INVALID_START;
    }

    private void addTemplate(PreviewGeometry geometry, StructureTemplate template, BlockPos position,
                             Rotation rotation, Mirror mirror, BlockPos pivot, Request request) {
        Map<Long, PreviewColumn> model = templates.get(template);
        if (model == null) {
            model = compile(template, request);
            if (model == null) { complete = false; return; }
            long bytes = model.values().stream().mapToLong(column -> 104L + 24L * column.spans().size()).sum();
            if (retainedTemplateBytes + bytes > 4L * 1024 * 1024 || templates.size() >= 128) {
                templates.clear();
                retainedTemplateBytes = 0;
            }
            if (bytes <= 4L * 1024 * 1024) { templates.put(template, model); retainedTemplateBytes += bytes; }
            BAKED.increment();
        }
        for (var entry : model.entrySet()) {
            int x = (int) (entry.getKey() >> 32), z = (int) (long) entry.getKey();
            BlockPos transformed = StructureTemplate.transform(new BlockPos(x, 0, z), mirror, rotation, pivot).offset(position);
            if (transformed.getX() < request.minX() || transformed.getX() > request.maxX()
                || transformed.getZ() < request.minZ() || transformed.getZ() > request.maxZ()) continue;
            for (PreviewColumn.Span span : entry.getValue().spans()) geometry.add(transformed.getX(), transformed.getZ(),
                position.getY() + span.bottom(), position.getY() + span.top(), span.material(), Integer.MAX_VALUE);
        }
    }

    private static Map<Long, PreviewColumn> compile(StructureTemplate template, Request request) {
        var palettes = ((StructureTemplatePreviewAccessor) template).lc2h$previewPalettes();
        if (palettes.isEmpty()) return Map.of();
        var blocks = palettes.get(0).blocks();
        if (blocks.size() > 262144) return Map.of();
        Map<Long, TreeMap<Integer, Integer>> columns = new HashMap<>();
        int checked = 0;
        for (var block : blocks) {
            if ((checked++ & 1023) == 0 && request.expired()) return null;
            if (block.state().isAir() || block.state().is(Blocks.STRUCTURE_VOID)
                || block.state().is(Blocks.JIGSAW) || block.state().is(Blocks.STRUCTURE_BLOCK)) continue;
            columns.computeIfAbsent(PreviewColumn.key(block.pos().getX(), block.pos().getZ()), ignored -> new TreeMap<>())
                .put(block.pos().getY(), Block.getId(block.state()));
        }
        PreviewGeometry geometry = new PreviewGeometry(16384);
        columns.forEach((key, ys) -> {
            int start = Integer.MIN_VALUE, previous = Integer.MIN_VALUE, material = 0;
            for (var entry : ys.entrySet()) {
                if (start != Integer.MIN_VALUE && (entry.getKey() != previous + 1 || entry.getValue() != material)) {
                    geometry.add((int) (key >> 32), (int) (long) key, start, previous + 1, material, Integer.MAX_VALUE);
                    start = Integer.MIN_VALUE;
                }
                if (start == Integer.MIN_VALUE) { start = entry.getKey(); material = entry.getValue(); }
                previous = entry.getKey();
            }
            if (start != Integer.MIN_VALUE) geometry.add((int) (key >> 32), (int) (long) key,
                start, previous + 1, material, Integer.MAX_VALUE);
        });
        return geometry.freeze();
    }

    private record StartKey(Holder<StructureSet> set, long chunk) { }
}
