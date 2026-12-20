package org.admany.lc2h.mixin.lostcities.command;

import com.mojang.brigadier.context.CommandContext;
import mcjty.lostcities.commands.CommandLocate;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.resources.ResourceLocation;
import org.admany.lc2h.worldgen.lostcities.LocateSearch;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = CommandLocate.class, remap = false)
public class MixinCommandLocateAsync {
    @Inject(method = "run", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void lc2h$asyncLocate(CommandContext<CommandSourceStack> context, CallbackInfoReturnable<Integer> cir) {
        try {
            ResourceLocation target = context.getArgument("name", ResourceLocation.class);
            cir.setReturnValue(LocateSearch.start(context.getSource(), target));
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException ignored) {
            cir.setReturnValue(0);
        } catch (Throwable t) {
            return;
        }
    }
}
