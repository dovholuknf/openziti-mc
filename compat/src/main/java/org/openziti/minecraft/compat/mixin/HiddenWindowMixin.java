package org.openziti.minecraft.compat.mixin;

import com.mojang.blaze3d.platform.Window;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Test client only: keep the game window hidden and unfocused. It still has a graphics context and renders every
 * frame (into Minecraft's own framebuffer), which is all the checks need, but it never appears or takes focus.
 *
 * Up to 1.21.x the constructor creates a GLFW window; 26.1 to 26.3 a static createGlfwWindow does; from 26.4 the
 * window is an SDL3 one created hidden and shown by show(). GLFW is reached by reflection so this compiles on 26.4,
 * which no longer ships it. Every injector is optional.
 */
@Mixin(Window.class)
public abstract class HiddenWindowMixin {
    @Inject(
        method = "<init>",
        at = @At(value = "INVOKE", target = "Lorg/lwjgl/glfw/GLFW;glfwCreateWindow(IILjava/lang/CharSequence;JJ)J",
            remap = false),
        require = 0, expect = 0
    )
    private void compat$hiddenUnfocused(CallbackInfo ci) {
        glfwHints();
    }

    @Inject(
        method = "createGlfwWindow",
        at = @At(value = "INVOKE", target = "Lorg/lwjgl/glfw/GLFW;glfwCreateWindow(IILjava/lang/CharSequence;JJ)J",
            remap = false),
        require = 0, expect = 0
    )
    private static void compat$hiddenUnfocusedStatic(CallbackInfoReturnable<Long> cir) {
        glfwHints();
    }

    @Inject(method = "show", at = @At("HEAD"), cancellable = true, require = 0, expect = 0)
    private void compat$neverShow(CallbackInfo ci) {
        ci.cancel();
    }

    private static void glfwHints() {
        try {
            Class<?> glfw = Class.forName("org.lwjgl.glfw.GLFW");
            var hint = glfw.getMethod("glfwWindowHint", int.class, int.class);
            int no = glfw.getField("GLFW_FALSE").getInt(null);
            for (String name : new String[]{"GLFW_VISIBLE", "GLFW_FOCUSED", "GLFW_FOCUS_ON_SHOW"}) {
                hint.invoke(null, glfw.getField(name).getInt(null), no);
            }
        } catch (ReflectiveOperationException ignored) {
            // No GLFW on this version.
        }
    }
}
