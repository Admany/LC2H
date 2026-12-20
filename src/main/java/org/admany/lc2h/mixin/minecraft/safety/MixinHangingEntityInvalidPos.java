package org.admany.lc2h.mixin.minecraft.safety;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.decoration.HangingEntity;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(HangingEntity.class)
public abstract class MixinHangingEntityInvalidPos extends Entity {
    protected MixinHangingEntityInvalidPos(EntityType<?> entityType, Level level) {
        super(entityType, level);
    }

    @Inject(method = "tick", at = @At("HEAD"), cancellable = true, require = 0, expect = 0)
    private void lc2h$skipInvalidHangingEntityLog(CallbackInfo ci) {
        handleInvalidHangingEntity(ci);
    }

    @Inject(method = "m_8119_", at = @At("HEAD"), cancellable = true, require = 0, expect = 0, remap = false)
    private void lc2h$skipInvalidHangingEntityLogSrg(CallbackInfo ci) {
        handleInvalidHangingEntity(ci);
    }

    private void handleInvalidHangingEntity(CallbackInfo ci) {
        Level level = this.level();
        boolean survives;
        try {
            survives = ((HangingEntity) (Object) this).survives();
        } catch (Throwable ignored) {
            return;
        }
        if (level != null && !level.isClientSide && !survives) {
            this.discard();
            ci.cancel();
        }
    }
}
