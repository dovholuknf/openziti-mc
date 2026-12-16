package org.openziti.minecraft.voice;

import net.fabricmc.loader.api.FabricLoader;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * openziti-voice.mixins.json: the mixins into Simple Voice Chat apply only when that mod is installed, and this
 * records which ones did. Voice goes over OpenZiti or zrok only when the mixin that holds Simple Voice Chat's final
 * socket choice to the tunnel is in place; without it, voice stays off on a Ziti connection.
 */
public final class VoiceMixinPlugin implements IMixinConfigPlugin {

    public static final String CLIENT_GUARD = "ClientPluginManagerMixin";
    public static final String SERVER_GUARD = "PluginManagerMixin";

    private static final Set<String> APPLIED = ConcurrentHashMap.newKeySet();

    /** True once {@code mixin} (simple name) was applied to its Simple Voice Chat class. */
    public static boolean applied(String mixin) {
        return APPLIED.contains(mixin);
    }

    /**
     * Loads a Simple Voice Chat class, so its mixins have been applied (or failed) by the time {@link #applied}
     * answers. False when it is not there.
     */
    public static boolean load(String className) {
        try {
            Class.forName(className, false, VoiceMixinPlugin.class.getClassLoader());
            return true;
        } catch (Exception | LinkageError t) {
            return false;
        }
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        return FabricLoader.getInstance().isModLoaded("voicechat");
    }

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
        APPLIED.add(mixinClassName.substring(mixinClassName.lastIndexOf('.') + 1));
    }

    @Override public void onLoad(String mixinPackage) {}
    @Override public String getRefMapperConfig() { return null; }
    @Override public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {}
    @Override public List<String> getMixins() { return null; }
    @Override public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {}
}
