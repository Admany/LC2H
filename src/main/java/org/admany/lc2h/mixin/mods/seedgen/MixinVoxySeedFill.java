package org.admany.lc2h.mixin.mods.seedgen;

import org.admany.lc2h.compat.seedgen.VoxyPreviewRefresh;
import org.admany.lc2h.compat.seedgen.VoxyTileRevisions;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "mobius.voxyseedgen.voxy.SeedFill", remap = false)
public abstract class MixinVoxySeedFill {
    @Unique private final VoxyTileRevisions lc2h$tiles = new VoxyTileRevisions();
    @Unique private final ThreadLocal<VoxyTileRevisions.Ticket> lc2h$writing = new ThreadLocal<>();

    @Inject(method = "runPass", at = @At("HEAD"), require = 0)
    private void lc2h$bind(@Coerce Object terrain, @Coerce Object engine, long[] tiles, boolean asked, CallbackInfo callback) {
        VoxyPreviewRefresh.bind(lc2h$tiles, terrain);
    }

    @Inject(method = "tilesUnwritten", at = @At("RETURN"), cancellable = true, require = 0)
    private void lc2h$refresh(CallbackInfoReturnable<long[]> callback) {
        callback.setReturnValue(lc2h$tiles.appendRefreshes(callback.getReturnValue()));
    }

    @Redirect(method = "work", at = @At(value = "INVOKE", target = "Lmobius/voxyseedgen/voxy/WrittenTiles;holds(II)Z"), require = 0)
    private boolean lc2h$stale(@Coerce Object written, int x, int z) throws ReflectiveOperationException {
        lc2h$writing.set(lc2h$tiles.begin(x, z));
        if (lc2h$tiles.needsRefresh(x, z)) return false;
        return (boolean) lc2h$writtenMethods.get(written.getClass())[0].invoke(written, x, z);
    }

    @Unique private static final ClassValue<java.lang.reflect.Method[]> lc2h$writtenMethods = new ClassValue<>() {
        @Override protected java.lang.reflect.Method[] computeValue(Class<?> type) {
            try {
                var holds = type.getDeclaredMethod("holds", int.class, int.class);
                var wrote = type.getDeclaredMethod("wrote", int.class, int.class, int.class);
                holds.setAccessible(true);
                wrote.setAccessible(true);
                return new java.lang.reflect.Method[]{holds, wrote};
            } catch (ReflectiveOperationException failure) { throw new IllegalStateException(failure); }
        }
    };

    @Redirect(method = "work", at = @At(value = "INVOKE", target = "Lmobius/voxyseedgen/voxy/WrittenTiles;wrote(III)V"), require = 0)
    private void lc2h$acknowledge(@Coerce Object written, int x, int z, int detail) throws ReflectiveOperationException {
        lc2h$writtenMethods.get(written.getClass())[1].invoke(written, x, z, detail);
        VoxyTileRevisions.Ticket ticket = lc2h$writing.get();
        lc2h$writing.remove();
        if (ticket != null) lc2h$tiles.complete(ticket);
    }

    @Redirect(method = "work", at = @At(value = "INVOKE",
        target = "Lmobius/voxyseedgen/voxy/SeedFill;writeTile(Lmobius/voxyseedgen/terrain/SeedTerrain;IIJIIILmobius/voxyseedgen/voxy/VoxyChunkWriter;Lmobius/voxyseedgen/voxy/LadderWriter;)Z"), require = 0)
    private boolean lc2h$keepDetail(@Coerce Object fill, @Coerce Object terrain, int x, int z, long skipped,
                                    int chunks, int finest, int coarsest, @Coerce Object writer, @Coerce Object ladder)
                                    throws ReflectiveOperationException {
        return (boolean) lc2h$writeTile.get(fill.getClass()).invoke(fill, terrain, x, z, skipped, chunks,
            lc2h$tiles.finestLevel(x, z, finest), coarsest, writer, ladder);
    }

    @Unique private static final ClassValue<java.lang.reflect.Method> lc2h$writeTile = new ClassValue<>() {
        @Override protected java.lang.reflect.Method computeValue(Class<?> type) {
            for (var method : type.getDeclaredMethods()) {
                if (method.getName().equals("writeTile") && method.getParameterCount() == 9) {
                    method.setAccessible(true);
                    return method;
                }
            }
            throw new IllegalStateException("Missing Voxy tile writer");
        }
    };

    @Inject(method = "writeTile", at = @At("HEAD"), require = 0)
    private void lc2h$begin(@Coerce Object terrain, int x, int z, long skipped, int chunks, int finest, int coarsest,
                           @Coerce Object writer, @Coerce Object ladder, CallbackInfoReturnable<Boolean> callback) {
        lc2h$writing.set(lc2h$tiles.begin(x, z, finest));
    }

    @Inject(method = "writeTile", at = @At("RETURN"), require = 0)
    private void lc2h$complete(CallbackInfoReturnable<Boolean> callback) {
        VoxyTileRevisions.Ticket ticket = lc2h$writing.get();
        if (ticket != null) lc2h$tiles.complete(ticket);
    }
}
