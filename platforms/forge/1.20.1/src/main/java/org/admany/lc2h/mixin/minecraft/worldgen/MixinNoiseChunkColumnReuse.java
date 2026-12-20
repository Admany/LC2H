package org.admany.lc2h.mixin.minecraft.worldgen;

import it.unimi.dsi.fastutil.longs.Long2IntMap;
import net.minecraft.core.QuartPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.Aquifer;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.NoiseChunk;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.NoiseRouter;
import net.minecraft.world.level.levelgen.NoiseSettings;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.blending.Blender;
import org.admany.lc2h.mixin.accessor.minecraft.NoiseChunkCache2DAccessor;
import org.admany.lc2h.mixin.accessor.minecraft.NoiseChunkCacheOnceAccessor;
import org.admany.lc2h.mixin.accessor.minecraft.NoiseChunkFlatCacheAccessor;
import org.admany.lc2h.worldgen.noise.ColumnNoiseChunk;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Mixin(NoiseChunk.class)
public abstract class MixinNoiseChunkColumnReuse implements ColumnNoiseChunk {
    @Unique
    private static final double[][] LC2H$EMPTY_FLAT = new double[0][];

    @Shadow @Final @Mutable private int firstCellX;
    @Shadow @Final @Mutable private int firstCellZ;
    @Shadow @Final @Mutable int firstNoiseX;
    @Shadow @Final @Mutable int firstNoiseZ;
    @Shadow @Final int cellCountXZ;
    @Shadow @Final private int cellWidth;
    @Shadow @Final private int noiseSizeXZ;
    @Shadow @Final private NoiseSettings noiseSettings;
    @Shadow @Final private Map<DensityFunction, DensityFunction> wrapped;
    @Shadow @Final private Long2IntMap preliminarySurfaceLevel;
    @Shadow @Final @Mutable private Aquifer aquifer;
    @Shadow @Final private Blender blender;
    @Shadow private long lastBlendingDataPos;
    @Shadow private Blender.BlendingOutput lastBlendingOutput;
    @Shadow private boolean interpolating;
    @Shadow private boolean fillingCell;
    @Shadow private long interpolationCounter;
    @Shadow private long arrayInterpolationCounter;

    @Unique private NoiseRouter lc2h$wrappedRouter;
    @Unique private boolean lc2h$columnOnly;
    @Unique private boolean lc2h$fillingFirstSlice;

    @ModifyVariable(method = "<init>", at = @At("STORE"), ordinal = 1)
    private NoiseRouter lc2h$captureWrappedRouter(NoiseRouter router) {
        this.lc2h$wrappedRouter = router;
        return router;
    }

    @Inject(method = "fillSlice", at = @At("HEAD"))
    private void lc2h$noteSlice(boolean firstSlice, int cellX, CallbackInfo ci) {
        this.lc2h$fillingFirstSlice = firstSlice;
    }

    @Redirect(method = "fillSlice",
        at = @At(value = "FIELD", target = "Lnet/minecraft/world/level/levelgen/NoiseChunk;cellCountXZ:I",
            opcode = Opcodes.GETFIELD))
    private int lc2h$columnSliceCount(NoiseChunk self) {
        if (!this.lc2h$columnOnly) {
            return this.cellCountXZ;
        }

        return this.lc2h$fillingFirstSlice ? 0 : -1;
    }

    @Redirect(method = "m_209215_",
        at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/levelgen/Aquifer;m_207104_(Lnet/minecraft/world/level/levelgen/DensityFunction$FunctionContext;D)Lnet/minecraft/world/level/block/state/BlockState;"),
        remap = false, require = 1)
    private net.minecraft.world.level.block.state.BlockState lc2h$substance(Aquifer aquifer,
                                                                           DensityFunction.FunctionContext context,
                                                                           double density) {
        if (aquifer instanceof org.admany.lc2h.worldgen.noise.AquiferSubstance fast) {
            return fast.lc2h$substance(context, density);
        }
        return aquifer.computeSubstance(context, density);
    }

    @Shadow
    protected abstract net.minecraft.world.level.block.state.BlockState getInterpolatedState();

    @Override
    public net.minecraft.world.level.block.state.BlockState lc2h$interpolatedState() {
        return this.getInterpolatedState();
    }

    @Override
    public void lc2h$setColumnOnly(boolean columnOnly) {
        this.lc2h$columnOnly = columnOnly;
    }

    @Override
    public boolean lc2h$relocateColumn(int startBlockX, int startBlockZ, RandomState random,
                                       NoiseGeneratorSettings settings, Aquifer.FluidPicker fluidPicker) {
        NoiseRouter router = this.lc2h$wrappedRouter;
        if (router == null || this.blender != Blender.empty() || this.cellCountXZ != 1) {
            return false;
        }
        this.firstCellX = Math.floorDiv(startBlockX, this.cellWidth);
        this.firstCellZ = Math.floorDiv(startBlockZ, this.cellWidth);
        this.firstNoiseX = QuartPos.fromBlock(startBlockX);
        this.firstNoiseZ = QuartPos.fromBlock(startBlockZ);
        this.interpolating = false;
        this.fillingCell = false;
        this.interpolationCounter = 0L;
        this.arrayInterpolationCounter = 0L;
        this.lastBlendingDataPos = ChunkPos.INVALID_CHUNK_POS;
        this.lastBlendingOutput = new Blender.BlendingOutput(1.0D, 0.0D);

        if (this.preliminarySurfaceLevel.size() > 4096) {
            this.preliminarySurfaceLevel.clear();
        }

        if (this.lc2h$flats == null) {
            List<NoiseChunkCacheOnceAccessor> onceList = new ArrayList<>();
            List<NoiseChunkCache2DAccessor> cache2dList = new ArrayList<>();
            List<NoiseChunkFlatCacheAccessor> flatList = new ArrayList<>();

            java.util.Set<DensityFunction> seen = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
            for (DensityFunction function : this.wrapped.values()) {
                if (!seen.add(function)) {
                    continue;
                }
                if (function instanceof NoiseChunkCacheOnceAccessor once) {
                    onceList.add(once);
                } else if (function instanceof NoiseChunkCache2DAccessor cache2d) {
                    cache2dList.add(cache2d);
                } else if (function instanceof NoiseChunkFlatCacheAccessor flat) {
                    String filler = flat.lc2h$noiseFiller().getClass().getName();

                    if (!filler.endsWith("$BlendAlpha") && !filler.endsWith("$BlendOffset")) {
                        flatList.add(flat);
                    }
                }
            }
            this.lc2h$onces = onceList.toArray(new NoiseChunkCacheOnceAccessor[0]);
            this.lc2h$cache2ds = cache2dList.toArray(new NoiseChunkCache2DAccessor[0]);
            this.lc2h$flats = flatList.toArray(new NoiseChunkFlatCacheAccessor[0]);
        }
        for (NoiseChunkCacheOnceAccessor once : this.lc2h$onces) {
            once.lc2h$setLastCounter(0L);
            once.lc2h$setLastArrayCounter(0L);
            once.lc2h$setLastValue(0.0D);
            once.lc2h$setLastArray(null);
        }
        for (NoiseChunkCache2DAccessor cache2d : this.lc2h$cache2ds) {
            cache2d.lc2h$setLastPos2D(ChunkPos.INVALID_CHUNK_POS);
            cache2d.lc2h$setLastValue(0.0D);
        }
        List<NoiseChunkFlatCacheAccessor> flats = java.util.Arrays.asList(this.lc2h$flats);

        double[][][] arrays = new double[flats.size()][][];
        for (int i = 0; i < arrays.length; i++) {
            arrays[i] = flats.get(i).lc2h$values();
            flats.get(i).lc2h$setValues(LC2H$EMPTY_FLAT);
        }
        for (int i = 0; i < arrays.length; i++) {
            NoiseChunkFlatCacheAccessor flat = flats.get(i);
            DensityFunction filler = flat.lc2h$noiseFiller();
            double[][] values = arrays[i];
            for (int qx = 0; qx <= this.noiseSizeXZ; qx++) {
                int blockX = QuartPos.toBlock(this.firstNoiseX + qx);
                for (int qz = 0; qz <= this.noiseSizeXZ; qz++) {
                    int blockZ = QuartPos.toBlock(this.firstNoiseZ + qz);
                    values[qx][qz] = filler.compute(new DensityFunction.SinglePointContext(blockX, 0, blockZ));
                }
            }
            flat.lc2h$setValues(values);
        }

        if (settings.isAquifersEnabled()) {
            int chunkX = SectionPos.blockToSectionCoord(startBlockX);
            int chunkZ = SectionPos.blockToSectionCoord(startBlockZ);
            long chunkKey = ChunkPos.asLong(chunkX, chunkZ);

            if (chunkKey != this.lc2h$aquiferChunk || random != this.lc2h$aquiferRandomState
                || fluidPicker != this.lc2h$aquiferFluidPicker || this.aquifer == null) {
                this.aquifer = Aquifer.create((NoiseChunk) (Object) this, new ChunkPos(chunkX, chunkZ),
                    router, random.aquiferRandom(), this.noiseSettings.minY(), this.noiseSettings.height(), fluidPicker);
                this.lc2h$aquiferChunk = chunkKey;
                this.lc2h$aquiferRandomState = random;
                this.lc2h$aquiferFluidPicker = fluidPicker;
            }
        }
        return true;
    }

    @Unique
    private NoiseChunkCacheOnceAccessor[] lc2h$onces;
    @Unique
    private NoiseChunkCache2DAccessor[] lc2h$cache2ds;
    @Unique
    private NoiseChunkFlatCacheAccessor[] lc2h$flats;
    @Unique
    private long lc2h$aquiferChunk = Long.MIN_VALUE;
    @Unique
    private RandomState lc2h$aquiferRandomState;
    @Unique
    private Aquifer.FluidPicker lc2h$aquiferFluidPicker;
}
