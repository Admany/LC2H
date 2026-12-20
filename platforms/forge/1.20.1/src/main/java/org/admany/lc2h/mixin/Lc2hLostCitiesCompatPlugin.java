package org.admany.lc2h.mixin;

import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InnerClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;
import org.spongepowered.asm.service.MixinService;

import java.util.List;
import java.util.Set;

public final class Lc2hLostCitiesCompatPlugin implements IMixinConfigPlugin {
    @Override
    public void onLoad(String mixinPackage) {
    }

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        if (mixinClassName.endsWith(".MixinGlobalTodoReadyGate")) {
            return hasInnerClass(targetClassName, "GlobalTodo$TodoQueues");
        }
        if (mixinClassName.endsWith(".MixinLostCityTerrainFeatureAirSkip")) {
            return hasMethod(targetClassName, "moveUp", "(IIIZ)I");
        }
        if (mixinClassName.endsWith(".MixinLostCityTerrainFeatureAirSkipV12")) {
            return hasMethod(targetClassName, "moveUp", "(III)I");
        }
        return true;
    }

    private static boolean hasMethod(String targetClassName, String name, String desc) {
        try {
            ClassNode node = MixinService.getService().getBytecodeProvider().getClassNode(targetClassName);
            for (org.objectweb.asm.tree.MethodNode method : node.methods) {
                if (method.name.equals(name) && method.desc.equals(desc)) {
                    return true;
                }
            }
            return false;
        } catch (Throwable failure) {
            return false;
        }
    }

    private static boolean hasInnerClass(String targetClassName, String suffix) {
        try {
            ClassNode node = MixinService.getService().getBytecodeProvider().getClassNode(targetClassName);
            for (InnerClassNode inner : node.innerClasses) {
                if (inner.name.endsWith(suffix)) {
                    return true;
                }
            }
            return false;
        } catch (Throwable failure) {
            return false;
        }
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
    }

    @Override
    public List<String> getMixins() {
        return null;
    }

    @Override
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
    }

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
    }
}