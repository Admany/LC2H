package org.admany.lc2h.mixin.minecraft.worldgen;

import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.NoiseChunk;
import net.minecraft.world.level.levelgen.material.MaterialRuleList;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;

import java.util.List;

@Mixin(MaterialRuleList.class)
public abstract class MixinMaterialRuleListIndexed {
    @Shadow @Final private List<NoiseChunk.BlockStateFiller> materialRuleList;

    @Overwrite
    public BlockState calculate(DensityFunction.FunctionContext context) {
        List<NoiseChunk.BlockStateFiller> rules = this.materialRuleList;
        for (int i = 0, n = rules.size(); i < n; i++) {
            BlockState state = rules.get(i).calculate(context);
            if (state != null) {
                return state;
            }
        }
        return null;
    }
}