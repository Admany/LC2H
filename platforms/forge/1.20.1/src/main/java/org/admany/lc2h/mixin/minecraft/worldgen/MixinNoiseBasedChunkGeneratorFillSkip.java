package org.admany.lc2h.mixin.minecraft.worldgen;

import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.Aquifer;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseChunk;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.ChunkPos;
import org.admany.lc2h.worldgen.noise.FillSkipChunk;
import org.admany.lc2h.worldgen.noise.NoiseFillSkip;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(NoiseBasedChunkGenerator.class)
public abstract class MixinNoiseBasedChunkGeneratorFillSkip {
    @Unique
    private static final BlockState LC2H$AIR = Blocks.AIR.defaultBlockState();

    @Shadow @Final private Holder<NoiseGeneratorSettings> settings;

    @Shadow
    protected abstract NoiseChunk createNoiseChunk(ChunkAccess chunk, StructureManager structureManager,
                                                   Blender blender, RandomState randomState);

    @Shadow
    protected abstract BlockState debugPreliminarySurfaceLevel(NoiseChunk noiseChunk, int x, int y, int z,
                                                               BlockState state);

    @Inject(method = "doFill", at = @At("HEAD"), cancellable = true)
    private void lc2h$doFillWithSkip(Blender blender, StructureManager structureManager, RandomState randomState,
                                     ChunkAccess chunk, int minCellY, int cellCountY,
                                     CallbackInfoReturnable<ChunkAccess> cir) {
        if (!NoiseFillSkip.ENABLED) {
            return;
        }
        NoiseChunk noiseChunk = chunk.getOrCreateNoiseChunk(
            access -> this.createNoiseChunk(access, structureManager, blender, randomState));
        if (!(noiseChunk instanceof FillSkipChunk skipChunk)
            || !(noiseChunk instanceof org.admany.lc2h.worldgen.noise.ColumnNoiseChunk)) {
            return;
        }
        NoiseFillSkip.Plan plan = skipChunk.lc2h$buildFillPlan();
        if (plan == null || !plan.matches(minCellY, cellCountY, skipChunk.lc2h$cellWidth(), skipChunk.lc2h$cellHeight())) {
            return;
        }
        skipChunk.lc2h$setFillPlan(plan);
        try {
            cir.setReturnValue(lc2h$fill(plan, noiseChunk, chunk, minCellY, cellCountY));
        } finally {
            skipChunk.lc2h$setFillPlan(null);
        }
    }

    @Unique
    private ChunkAccess lc2h$fill(NoiseFillSkip.Plan plan, NoiseChunk noiseChunk, ChunkAccess chunk,
                                  int minCellY, int cellCountY) {
        boolean verify = NoiseFillSkip.VERIFY;
        BlockState defaultBlock = this.settings.value().defaultBlock();
        Heightmap oceanFloor = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.OCEAN_FLOOR_WG);
        Heightmap worldSurface = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.WORLD_SURFACE_WG);
        ChunkPos pos = chunk.getPos();
        int minX = pos.getMinBlockX();
        int minZ = pos.getMinBlockZ();
        Aquifer aquifer = noiseChunk.aquifer();
        noiseChunk.initializeForFirstCellX();
        BlockPos.MutableBlockPos mutable = new BlockPos.MutableBlockPos();
        int cellWidth = ((FillSkipChunk) noiseChunk).lc2h$cellWidth();
        int cellHeight = ((FillSkipChunk) noiseChunk).lc2h$cellHeight();
        int cellsX = 16 / cellWidth;
        int cellsZ = 16 / cellWidth;
        boolean voidTerrain = SharedConstants.debugVoidTerrain(pos);

        for (int cellX = 0; cellX < cellsX; cellX++) {
            noiseChunk.advanceCellX(cellX);
            for (int cellZ = 0; cellZ < cellsZ; cellZ++) {
                int sectionIndex = chunk.getSectionsCount() - 1;
                LevelChunkSection section = chunk.getSection(sectionIndex);
                for (int cellY = cellCountY - 1; cellY >= 0; cellY--) {
                    boolean skipped = plan.skip(cellX, cellY, cellZ);
                    if (skipped && !verify) {
                        continue;
                    }
                    noiseChunk.selectCellYZ(cellY, cellZ);
                    for (int inY = cellHeight - 1; inY >= 0; inY--) {
                        int y = (minCellY + cellY) * cellHeight + inY;
                        int localY = y & 15;
                        int index = chunk.getSectionIndex(y);
                        if (sectionIndex != index) {
                            sectionIndex = index;
                            section = chunk.getSection(index);
                        }
                        noiseChunk.updateForY(y, (double) inY / (double) cellHeight);
                        for (int inX = 0; inX < cellWidth; inX++) {
                            int x = minX + cellX * cellWidth + inX;
                            int localX = x & 15;
                            noiseChunk.updateForX(x, (double) inX / (double) cellWidth);
                            for (int inZ = 0; inZ < cellWidth; inZ++) {
                                int z = minZ + cellZ * cellWidth + inZ;
                                int localZ = z & 15;
                                noiseChunk.updateForZ(z, (double) inZ / (double) cellWidth);
                                BlockState state = ((org.admany.lc2h.worldgen.noise.ColumnNoiseChunk) noiseChunk)
                                    .lc2h$interpolatedState();
                                if (state == null) {
                                    state = defaultBlock;
                                }
                                state = this.debugPreliminarySurfaceLevel(noiseChunk, x, y, z, state);
                                if (skipped) {
                                    NoiseFillSkip.verifyBlock(state != LC2H$AIR, x, y, z);
                                }
                                if (state != LC2H$AIR && !voidTerrain) {
                                    section.setBlockState(localX, localY, localZ, state, false);
                                    oceanFloor.update(localX, y, localZ, state);
                                    worldSurface.update(localX, y, localZ, state);
                                    if (aquifer.shouldScheduleFluidUpdate() && !state.getFluidState().isEmpty()) {
                                        mutable.set(x, y, z);
                                        chunk.markPosForPostprocessing(mutable);
                                    }
                                }
                            }
                        }
                    }
                }
            }
            noiseChunk.swapSlices();
        }
        noiseChunk.stopInterpolation();
        return chunk;
    }
}
