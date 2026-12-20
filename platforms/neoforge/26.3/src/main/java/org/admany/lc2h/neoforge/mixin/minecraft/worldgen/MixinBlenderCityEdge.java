package org.admany.lc2h.neoforge.mixin.minecraft.worldgen;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import mcjty.lostcities.config.LostCityProfile;
import mcjty.lostcities.worldgen.IDimensionInfo;
import net.minecraft.core.QuartPos;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.CarvingMask;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.levelgen.blending.BlendingData;
import net.minecraft.world.level.levelgen.densityfunction.DensityVolume;
import org.admany.lc2h.neoforge.config.ConfigManager;
import org.admany.lc2h.neoforge.mixin.accessor.minecraft.BlenderFactory;
import org.admany.lc2h.neoforge.util.chunk.ChunkPostProcessor;
import org.admany.lc2h.neoforge.util.server.DimensionInfoAccessor;
import org.admany.lc2h.neoforge.worldgen.terrain.CityBlendTarget;
import org.admany.lc2h.neoforge.worldgen.terrain.CityDensityTransform;
import org.admany.lc2h.neoforge.worldgen.terrain.CityShiftField;
import org.admany.lc2h.neoforge.worldgen.terrain.MountainCityBlendDiagnostics;
import org.admany.lc2h.neoforge.worldgen.terrain.NaturalHeightSampler;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Arrays;
import java.util.concurrent.atomic.AtomicInteger;

@Mixin(Blender.class)
public abstract class MixinBlenderCityEdge implements CityDensityTransform {
    @Shadow @Final private Long2ObjectOpenHashMap<BlendingData> heightAndBiomeBlendingData;
    @Shadow @Final private Long2ObjectOpenHashMap<BlendingData> densityBlendingData;
    @Shadow @Final private CarvingMask.Filter carvingFilter;

    @Unique
    private static final double FULL_BLEND_SHIFT = readDouble("lc2h.terrain.shift.fullBlendAt", 8.0D, 1.0D, 64.0D);

    @Unique
    private static final AtomicInteger LC2H_LOGS = new AtomicInteger();
    @Unique
    private static final org.apache.logging.log4j.Logger LC2H_LOG = org.apache.logging.log4j.LogManager.getLogger("LC2H/CityBlend");

    @Unique
    private boolean lc2h$active;
    @Unique
    private CityShiftField.Context lc2h$context;
    @Unique
    private long[] lc2h$sampleKeys;
    @Unique
    private double[] lc2h$sampleValues;

    @Inject(method = "of", at = @At("RETURN"), cancellable = true)
    private static void lc2h$replaceForCityEdge(WorldGenRegion region, CallbackInfoReturnable<Blender> cir) {
        if (!ConfigManager.CITY_BLEND_ENABLED || region == null) {
            return;
        }
        MountainCityBlendDiagnostics.seen();
        IDimensionInfo provider = DimensionInfoAccessor.getForLevel(region);
        if (provider == null || provider.getType() == null) {
            MountainCityBlendDiagnostics.noProvider();
            return;
        }
        LostCityProfile profile;
        try {
            profile = provider.getProfile();
        } catch (Exception ignored) {
            MountainCityBlendDiagnostics.noProfile();
            return;
        }
        if (profile == null) {
            MountainCityBlendDiagnostics.noProfile();
            return;
        }
        NaturalHeightSampler.LevelSampler heights = NaturalHeightSampler.forLevel(region);
        if (heights == null) {
            MountainCityBlendDiagnostics.noProvider();
            return;
        }
        CityShiftField.Context context = CityShiftField.context(provider, profile, heights);
        if (context == null || !context.settings().enabled()) {
            return;
        }

        CityBlendTarget.Target target = CityBlendTarget.current();
        ChunkPos center = target == null ? region.getCenter() : new ChunkPos(target.chunkX(), target.chunkZ());
        MountainCityBlendDiagnostics.blenderSeen(provider.getType(), center.x(), center.z());
        double centreShift = 0.0D;
        for (int dz = -1; dz <= 1; dz++) {
            for (int dx = -1; dx <= 1; dx++) {
                centreShift = Math.max(centreShift,
                    CityShiftField.shiftAtChunk(context, center.x() + dx, center.z() + dz));
            }
        }

        boolean cachedInfluence = CityShiftField.hasCachedPositiveShiftNear(
            context, center.x(), center.z(), context.settings().halo() + 1);
        if (centreShift <= 0.0D && !cachedInfluence) {
            return;
        }

        Blender existing = cir.getReturnValue();
        if (existing == null) {
            return;
        }
        MixinBlenderCityEdge existingState = (MixinBlenderCityEdge) (Object) existing;
        Blender blender = BlenderFactory.lc2h$create(
            new Long2ObjectOpenHashMap<>(existingState.heightAndBiomeBlendingData),
            new Long2ObjectOpenHashMap<>(existingState.densityBlendingData),
            existingState.carvingFilter);
        MixinBlenderCityEdge state = (MixinBlenderCityEdge) (Object) blender;
        state.lc2h$context = context;
        state.lc2h$sampleKeys = new long[512];
        Arrays.fill(state.lc2h$sampleKeys, Long.MIN_VALUE);
        state.lc2h$sampleValues = new double[state.lc2h$sampleKeys.length];
        state.lc2h$active = true;

        MountainCityBlendDiagnostics.applied(provider.getType(), center.x(), center.z(),
            state.lc2h$verticalDensityShift((center.x() << 4) + 8, (center.z() << 4) + 8));
        MountainCityBlendDiagnostics.blenderApplied(provider.getType(), center.x(), center.z());
        if (LC2H_LOGS.incrementAndGet() <= 40) {
            LC2H_LOG.debug("city blender active chunk={},{} centreShift={}", center.x(), center.z(), centreShift);
        }

        ChunkPostProcessor.noteGeneratedChunk(provider.getType(), center.x(), center.z());
        cir.setReturnValue(blender);
    }

    @Inject(method = "isEmpty", at = @At("RETURN"), cancellable = true)
    private void lc2h$activeIsNotEmpty(CallbackInfoReturnable<Boolean> cir) {
        if (this.lc2h$active) {
            cir.setReturnValue(Boolean.FALSE);
        }
    }

    @Inject(method = "blendOffsetAndFactor(Lnet/minecraft/world/level/levelgen/densityfunction/DensityVolume;)Lnet/minecraft/world/level/levelgen/blending/Blender$OutputBuffer;",
        at = @At("RETURN"))
    private void lc2h$shiftBlendBuffer(DensityVolume volume, CallbackInfoReturnable<Blender.OutputBuffer> cir) {
        if (!this.lc2h$active || this.lc2h$context == null) {
            return;
        }
        Blender.OutputBuffer buffer = cir.getReturnValue();
        if (buffer == null) {
            return;
        }
        MountainCityBlendDiagnostics.blendCall();
        int shiftedColumns = 0;
        int anyShift = 0;
        float[] alphas = buffer.alphas();
        float[] offsets = buffer.offsets();
        int countX = buffer.cellCountX();
        int countZ = buffer.cellCountZ();
        NaturalHeightSampler.LevelSampler heights = this.lc2h$context.terrain();
        for (int cellZ = 0; cellZ < countZ; cellZ++) {
            for (int cellX = 0; cellX < countX; cellX++) {
                int blockX = QuartPos.toBlock(buffer.minCellX() + cellX);
                int blockZ = QuartPos.toBlock(buffer.minCellZ() + cellZ);
                double shift = this.lc2h$verticalDensityShift(blockX, blockZ);
                if (shift <= 0.0D) {
                    continue;
                }
                anyShift++;
                int natural = heights.blockHeight(blockX, blockZ);
                if (natural <= volume.minBlockY()) {
                    continue;
                }
                double weight = Math.min(1.0D, shift / FULL_BLEND_SHIFT);
                double target = lc2h$heightToOffset(natural - shift);
                int index = cellX + cellZ * countX;
                double alpha = alphas[index];
                double existingWeight = 1.0D - alpha;
                double newWeight = alpha * weight;
                double total = existingWeight + newWeight;
                if (total <= 0.0D) {
                    continue;
                }
                offsets[index] = (float) ((offsets[index] * existingWeight + target * newWeight) / total);
                alphas[index] = (float) (alpha * (1.0D - weight));
                MountainCityBlendDiagnostics.densityShifted(shift);
                shiftedColumns++;
            }
        }
        if (LC2H_LOGS.incrementAndGet() <= 120) {
            LC2H_LOG.debug("city blend buffer cells={}x{} positiveShift={} shiftedColumns={}", countX, countZ, anyShift, shiftedColumns);
        }
    }

    @Override
    public boolean lc2h$isDensityTransformActive() {
        return this.lc2h$active;
    }

    @Override
    public double lc2h$verticalDensityShift(int blockX, int blockZ) {
        if (!this.lc2h$active) {
            return 0.0D;
        }
        long key = (((long) blockX) << 32) ^ (blockZ & 0xffffffffL);
        int index = lc2h$sampleIndex(key, this.lc2h$sampleKeys.length);
        if (this.lc2h$sampleKeys[index] == key) {
            return this.lc2h$sampleValues[index];
        }
        double shift = CityShiftField.sample(this.lc2h$context, blockX, blockZ);
        this.lc2h$sampleValues[index] = shift;
        this.lc2h$sampleKeys[index] = key;
        return shift;
    }

    @Unique
    private static int lc2h$sampleIndex(long key, int capacity) {
        long mixed = key ^ (key >>> 33);
        mixed *= 0xff51afd7ed558ccDL;
        mixed ^= mixed >>> 33;
        return ((int) mixed) & (capacity - 1);
    }

    @Unique
    private static double lc2h$heightToOffset(double height) {
        double targetY = height + 0.5D;
        double targetYMod = Math.floorMod((long) Math.floor(targetY), 8L) + (targetY - Math.floor(targetY));
        return (32.0D * (targetY - 128.0D) - 3.0D * (targetY - 120.0D) * targetYMod + 3.0D * targetYMod * targetYMod)
            / (128.0D * (32.0D - 3.0D * targetYMod));
    }

    @Unique
    private static double readDouble(String key, double fallback, double min, double max) {
        try {
            return Math.max(min, Math.min(max, Double.parseDouble(System.getProperty(key, Double.toString(fallback)))));
        } catch (RuntimeException ignored) {
            return fallback;
        }
    }
}
