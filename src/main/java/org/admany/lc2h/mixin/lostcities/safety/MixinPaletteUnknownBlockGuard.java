package org.admany.lc2h.mixin.lostcities.safety;

import mcjty.lostcities.worldgen.lost.cityassets.Palette;
import mcjty.lostcities.varia.Tools;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.admany.lc2h.LC2H;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.Collections;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;

@Mixin(value = Palette.class, remap = false)
public class MixinPaletteUnknownBlockGuard {
    @Unique
    private static final int LC2H_PALETTE_STATE_CACHE_LIMIT = 16384;

    @Unique
    private static final ConcurrentHashMap<String, BlockState> LC2H_PALETTE_STATE_CACHE = new ConcurrentHashMap<>();

    @Unique
    private static final ConcurrentLinkedQueue<String> LC2H_PALETTE_STATE_CACHE_ORDER = new ConcurrentLinkedQueue<>();

    @Unique
    private static final Set<String> LC2H_WARNED_PALETTE_BLOCKS =
        Collections.newSetFromMap(new ConcurrentHashMap<>());

    @Redirect(
        method = "parsePaletteArray",
        at = @At(value = "INVOKE", target = "Lmcjty/lostcities/varia/Tools;stringToState(Ljava/lang/String;)Lnet/minecraft/world/level/block/state/BlockState;"),
        remap = false
    )
    private BlockState lc2h$safeStringToState(String s) {
        if (s == null) {
            return lc2h$parsePaletteState(null);
        }

        BlockState cached = LC2H_PALETTE_STATE_CACHE.get(s);
        if (cached != null) {
            return cached;
        }

        BlockState parsed = lc2h$parsePaletteState(s);
        synchronized (LC2H_PALETTE_STATE_CACHE) {
            cached = LC2H_PALETTE_STATE_CACHE.get(s);
            if (cached != null) {
                return cached;
            }
            LC2H_PALETTE_STATE_CACHE.put(s, parsed);
            LC2H_PALETTE_STATE_CACHE_ORDER.add(s);
            while (LC2H_PALETTE_STATE_CACHE.size() > LC2H_PALETTE_STATE_CACHE_LIMIT) {
                String oldest = LC2H_PALETTE_STATE_CACHE_ORDER.poll();
                if (oldest == null) {
                    break;
                }
                LC2H_PALETTE_STATE_CACHE.remove(oldest);
            }
        }
        return parsed;
    }

    @Unique
    private static BlockState lc2h$parsePaletteState(String s) {
        try {
            return Tools.stringToState(s);
        } catch (RuntimeException e) {
            String blockName = s == null ? "<null>" : s;
            if (LC2H_WARNED_PALETTE_BLOCKS.add(blockName)) {
                LC2H.LOGGER.warn("[LC2H] Ignoring unregistered block '{}' in Lost Cities palette; substituting air. ({})", blockName, e.getMessage());
            }
            return Blocks.AIR.defaultBlockState();
        }
    }
}
