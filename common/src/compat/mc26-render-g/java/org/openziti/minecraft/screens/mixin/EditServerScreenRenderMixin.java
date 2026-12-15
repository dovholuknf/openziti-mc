package org.openziti.minecraft.screens.mixin;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.openziti.minecraft.compat.ServerInfoScreen;
import org.openziti.minecraft.screens.EditServerDraw;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Minecraft 26.4 and later: draws Add Server through EditServerScreenMixin, for this render signature. */
@Mixin(targets = ServerInfoScreen.TARGET)
public abstract class EditServerScreenRenderMixin extends Screen {

    protected EditServerScreenRenderMixin(Component title) {
        super(title);
    }

    @Inject(method = "extractRenderState", at = @At("HEAD"), cancellable = true)
    private void zitimc$render(GuiGraphicsExtractor g, CallbackInfo ci) {
        ci.cancel();
        super.extractRenderState(g);
        ((EditServerDraw) this).zitimc$draw(g, w -> w.extractRenderState(g));
    }
}
