package org.admany.lc2h.util.runtime;

import java.util.function.Function;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;

public final class Lc2hBiomeSupplier implements Supplier<Holder<Biome>> {
    private final Function<BlockPos, Holder<Biome>> getter;
    private final BlockPos.MutableBlockPos pos;
    private int x;
    private int y;
    private int z;
    private Holder<Biome> value;

    public Lc2hBiomeSupplier(Function<BlockPos, Holder<Biome>> getter, BlockPos.MutableBlockPos pos) {
        this.getter = getter;
        this.pos = pos;
    }

    public void reset(int x, int y, int z) {
        this.x = x;
        this.y = y;
        this.z = z;
        this.value = null;
    }

    @Override
    public Holder<Biome> get() {
        Holder<Biome> cached = this.value;
        if (cached == null) {
            cached = this.getter.apply(this.pos.set(this.x, this.y, this.z));
            this.value = cached;
        }
        return cached;
    }
}
