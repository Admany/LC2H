package org.admany.lc2h.omni;

import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.List;
import java.util.Set;

public abstract class GateMixinPlugin implements IMixinConfigPlugin {
    private final String delegateName;
    private boolean active;
    private IMixinConfigPlugin delegate;

    protected GateMixinPlugin(String delegateName) {
        this.delegateName = delegateName;
    }

    @Override
    public void onLoad(String mixinPackage) {
        String tag = null;
        String root = null;
        if (mixinPackage != null && mixinPackage.startsWith(OmniVersion.ROOT)) {
            String rest = mixinPackage.substring(OmniVersion.ROOT.length());
            int dot = rest.indexOf('.');
            tag = dot < 0 ? rest : rest.substring(0, dot);
            root = OmniVersion.ROOT + tag + ".mixin.";
        }
        active = tag != null && OmniVersion.matches(tag);
        if (!active) {
            return;
        }
        if (delegateName != null) {
            try {
                Class<?> type = Class.forName(root + delegateName, true, GateMixinPlugin.class.getClassLoader());
                delegate = (IMixinConfigPlugin) type.getDeclaredConstructor().newInstance();
            } catch (ReflectiveOperationException | LinkageError ignored) {
                delegate = null;
            }
        }
        if (delegate != null) {
            delegate.onLoad(mixinPackage);
        }
    }

    @Override
    public String getRefMapperConfig() {
        return active && delegate != null ? delegate.getRefMapperConfig() : null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        if (!active) {
            return false;
        }
        return delegate == null || delegate.shouldApplyMixin(targetClassName, mixinClassName);
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
        if (active && delegate != null) {
            delegate.acceptTargets(myTargets, otherTargets);
        }
    }

    @Override
    public List<String> getMixins() {
        return active && delegate != null ? delegate.getMixins() : null;
    }

    @Override
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
        if (active && delegate != null) {
            delegate.preApply(targetClassName, targetClass, mixinClassName, mixinInfo);
        }
    }

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
        if (active && delegate != null) {
            delegate.postApply(targetClassName, targetClass, mixinClassName, mixinInfo);
        }
    }
}
