package org.admany.lc2h.mixin.minecraft.worldgen;

import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Aquifer;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.PositionalRandomFactory;
import org.admany.lc2h.mixin.accessor.minecraft.AquiferFluidStatusAccessor;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

import java.util.Arrays;
import java.util.concurrent.atomic.AtomicLong;

@Mixin(Aquifer.NoiseBasedAquifer.class)
public abstract class MixinNoiseBasedAquiferAirSkip implements org.admany.lc2h.worldgen.noise.AquiferColumnMode, org.admany.lc2h.worldgen.noise.AquiferSubstance,
    org.admany.lc2h.worldgen.noise.AquiferAirProof {
    @Unique
    private static final boolean LC2H_ENABLED =
        !"false".equalsIgnoreCase(System.getProperty("lc2h.aquiferAirSkip", "true"));

    @Unique
    private static final boolean LC2H_COLUMN_ENABLED =
        "true".equalsIgnoreCase(System.getProperty("lc2h.aquiferAirSkip.column", "false"));

    @Unique
    private boolean lc2h$columnMode;

    @Override
    public void lc2h$setColumnMode(boolean columnMode) {
        this.lc2h$columnMode = columnMode;
    }
    @Unique
    private static final int LC2H_VERIFY_LIMIT = Integer.getInteger("lc2h.aquiferAirSkip.verify", 0);
    @Unique
    private static final AtomicLong LC2H_VERIFIED = new AtomicLong();
    @Unique
    private static final AtomicLong LC2H_VERIFY_BAD = new AtomicLong();
    @Unique
    private static final int LC2H_UNSET = Integer.MIN_VALUE;

    @Shadow @Final private Aquifer.FluidPicker globalFluidPicker;
    @Shadow @Final private PositionalRandomFactory positionalRandomFactory;
    @Shadow @Final protected long[] aquiferLocationCache;
    @Shadow protected boolean shouldScheduleFluidUpdate;

    @Shadow
    protected abstract int getIndex(int gridX, int gridY, int gridZ);

    @Shadow
    private Aquifer.FluidStatus getAquiferStatus(long packedPos) {
        throw new AssertionError();
    }

    @Unique
    private int[] lc2h$maxLevel;

    @Override
    public BlockState lc2h$substance(DensityFunction.FunctionContext context, double density) {
        if (!LC2H_ENABLED || density > 0.0 || (lc2h$columnMode && !LC2H_COLUMN_ENABLED)) {
            return ((Aquifer) (Object) this).computeSubstance(context, density);
        }
        int x = context.blockX();
        int y = context.blockY();
        int z = context.blockZ();
        if (globalFluidPicker.computeFluid(x, y, z).at(y).is(Blocks.LAVA)) {
            return ((Aquifer) (Object) this).computeSubstance(context, density);
        }
        int max = lc2h$maxLevelFor(x, y, z);
        if (max == LC2H_UNSET || y < max + 5) {
            return ((Aquifer) (Object) this).computeSubstance(context, density);
        }
        BlockState air = Blocks.AIR.defaultBlockState();
        if (LC2H_VERIFY_LIMIT > 0 && LC2H_VERIFIED.get() < LC2H_VERIFY_LIMIT) {
            BlockState real = ((Aquifer) (Object) this).computeSubstance(context, density);
            long checked = LC2H_VERIFIED.incrementAndGet();
            if (real != air) {
                LC2H_VERIFY_BAD.incrementAndGet();
            }
            if (checked == LC2H_VERIFY_LIMIT) {
                org.admany.lc2h.LC2H.LOGGER.warn("[LC2H] aquifer air skip verify: checked={} bad={}",
                    checked, LC2H_VERIFY_BAD.get());
            }
            return real;
        }
        shouldScheduleFluidUpdate = true;
        return air;
    }
    @Override
    public boolean lc2h$airProofEnabled() {
        return LC2H_ENABLED && LC2H_VERIFY_LIMIT <= 0 && !(lc2h$columnMode && !LC2H_COLUMN_ENABLED);
    }

    @Override
    public boolean lc2h$provesAir(int x, int y, int z) {
        if (globalFluidPicker.computeFluid(x, y, z).at(y).is(Blocks.LAVA)) {
            return false;
        }
        int max = lc2h$maxLevelFor(x, y, z);
        return max != LC2H_UNSET && y >= max + 5;
    }

    @Unique
    private int lc2h$maxLevelFor(int x, int y, int z) {
        int gx = Math.floorDiv(x - 5, 16);
        int gy = Math.floorDiv(y + 1, 12);
        int gz = Math.floorDiv(z - 5, 16);
        int key = getIndex(gx, gy, gz);
        int[] maxLevels = lc2h$maxLevel;
        if (maxLevels == null) {
            maxLevels = new int[aquiferLocationCache.length];
            Arrays.fill(maxLevels, LC2H_UNSET);
            lc2h$maxLevel = maxLevels;
        }
        if (key < 0 || key >= maxLevels.length) {
            return LC2H_UNSET;
        }
        int max = maxLevels[key];
        if (max == LC2H_UNSET) {
            max = lc2h$computeMaxLevel(gx, gy, gz);
            maxLevels[key] = max;
        }
        return max;
    }

    @Unique
    private int lc2h$computeMaxLevel(int gx, int gy, int gz) {
        int max = Integer.MIN_VALUE + 16;
        for (int dx = 0; dx <= 1; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                for (int dz = 0; dz <= 1; dz++) {
                    int cx = gx + dx;
                    int cy = gy + dy;
                    int cz = gz + dz;
                    int idx = getIndex(cx, cy, cz);
                    long location = aquiferLocationCache[idx];
                    if (location == Long.MAX_VALUE) {
                        RandomSource random = positionalRandomFactory.at(cx, cy, cz);
                        location = BlockPos.asLong(cx * 16 + random.nextInt(10), cy * 12 + random.nextInt(9),
                            cz * 16 + random.nextInt(10));
                        aquiferLocationCache[idx] = location;
                    }
                    int level = ((AquiferFluidStatusAccessor) (Object) getAquiferStatus(location)).lc2h$fluidLevel();
                    if (level > max) {
                        max = level;
                    }
                }
            }
        }
        return max;
    }
}
