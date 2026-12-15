package org.openziti.minecraft.screens;

import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import net.fabricmc.api.EnvType;
import net.fabricmc.loader.api.FabricLoader;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Adds the screen mixins that only some Minecraft versions build (their source is in a
 * common/src/compat dir), so one openziti-screens.mixins.json serves every version.
 */
public final class ScreensMixinPlugin implements IMixinConfigPlugin {

    private static final String PACKAGE = "org.openziti.minecraft.screens.mixin.";
    private static final List<String> OPTIONAL = List.of("OnlineServerEntryMixin");

    @Override
    public List<String> getMixins() {
        List<String> present = new ArrayList<>();
        // These target client classes; getMixins() is not split by side like the config's "client" list.
        if (FabricLoader.getInstance().getEnvironmentType() != EnvType.CLIENT) return present;
        ClassLoader cl = ScreensMixinPlugin.class.getClassLoader();
        for (String name : OPTIONAL) {
            if (cl.getResource((PACKAGE + name).replace('.', '/') + ".class") != null) present.add(name);
        }
        return present;
    }

    @Override public void onLoad(String mixinPackage) {}
    @Override public String getRefMapperConfig() { return null; }
    @Override public boolean shouldApplyMixin(String targetClassName, String mixinClassName) { return true; }
    @Override public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {}
    @Override public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {}
    @Override public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {}
}
