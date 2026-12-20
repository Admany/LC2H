package org.admany.lc2h.mixin.minecraft.worldgen;

import net.minecraft.core.Holder;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Aquifer;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.RandomState;
import org.admany.lc2h.worldgen.noise.ColumnNoisePool;
import org.apache.commons.lang3.mutable.MutableObject;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.OptionalInt;
import java.util.function.Predicate;
import java.util.function.Supplier;

@Mixin(NoiseBasedChunkGenerator.class)
public abstract class MixinNoiseBasedChunkGeneratorColumnReuse {
    @Shadow @Final private Holder<NoiseGeneratorSettings> settings;
    @Shadow @Final private Supplier<Aquifer.FluidPicker> globalFluidPicker;

    @Inject(method = "iterateNoiseColumn", at = @At("HEAD"), cancellable = true)
    private void lc2h$pooledNoiseColumn(LevelHeightAccessor level, RandomState random, int x, int z,
                                        MutableObject<NoiseColumn> column, Predicate<BlockState> stop,
                                        CallbackInfoReturnable<OptionalInt> cir) {
        if (!ColumnNoisePool.ENABLED) {
            return;
        }
        OptionalInt result = ColumnNoisePool.iterate((NoiseBasedChunkGenerator) (Object) this, this.settings.value(),
            this.globalFluidPicker.get(), level, random, x, z, column, stop);
        if (result != null) {
            cir.setReturnValue(result);
        }
    }
}
