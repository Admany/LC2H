package org.admany.lc2h.neoforge.mixin.minecraft.worldgen;

import mcjty.lostcities.config.LostCityProfile;
import mcjty.lostcities.worldgen.IDimensionInfo;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.feature.GeodeFeature;
import org.admany.lc2h.neoforge.config.ConfigManager;
import org.admany.lc2h.neoforge.util.server.DimensionInfoAccessor;
import org.admany.lc2h.neoforge.worldgen.terrain.CityShiftField;
import org.admany.lc2h.neoforge.worldgen.terrain.NaturalHeightSampler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(GeodeFeature.class)
public abstract class MixinGeodeFeatureCityShift {
    @Unique
    private static final ThreadLocal<Boolean> LC2H_SHIFTED_GEODE = new ThreadLocal<>();

    @Inject(method = "place", at = @At("HEAD"), cancellable = true)
    private void lc2h$moveGeodeWithBlendedTerrain(WorldGenLevel level,
                                                  ChunkGenerator generator,
                                                  RandomSource random,
                                                  BlockPos origin,
                                                  CallbackInfoReturnable<Boolean> cir) {
        if (Boolean.TRUE.equals(LC2H_SHIFTED_GEODE.get())
            || !ConfigManager.CITY_BLEND_ENABLED
            || origin == null
            || !(level instanceof WorldGenRegion region)) {
            return;
        }
        IDimensionInfo provider = DimensionInfoAccessor.getForLevel(region);
        if (provider == null || provider.getType() == null) {
            return;
        }
        LostCityProfile profile;
        try {
            profile = provider.getProfile();
        } catch (Throwable ignored) {
            return;
        }
        if (profile == null) {
            return;
        }
        NaturalHeightSampler.LevelSampler heights = NaturalHeightSampler.forLevel(region);
        CityShiftField.Context shiftContext = CityShiftField.context(provider, profile, heights);
        if (shiftContext == null) {
            return;
        }
        int verticalShift = (int) Math.round(CityShiftField.sample(shiftContext, origin.getX(), origin.getZ()));
        if (verticalShift <= 0) {
            return;
        }
        LC2H_SHIFTED_GEODE.set(Boolean.TRUE);
        try {
            cir.setReturnValue(((GeodeFeature) (Object) this).place(level, generator, random, origin.offset(0, -verticalShift, 0)));
        } finally {
            LC2H_SHIFTED_GEODE.remove();
        }
    }
}