package org.openziti.minecraft.screens.mixin;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.DebugScreenOverlay;
import org.openziti.minecraft.net.ConnectionInfo;
import org.openziti.minecraft.screens.PlayChannel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/**
 * Adds the Ziti connection lines to the left column of F3. 26.3 draws each column with {@code extractLines(GuiGraphicsExtractor, List, boolean, int)}. The list is the screen's own copy, and a column that
 * cannot be changed is left alone.
 */
@Mixin(DebugScreenOverlay.class)
public abstract class DebugScreenOverlayMixin {

    @Inject(method = "extractLines", at = @At("HEAD"))
    private void openziti$zitiLines(GuiGraphicsExtractor graphics, List<String> lines, boolean left, int y, CallbackInfo ci) {
        if (!left) return;
        List<String> extra = ConnectionInfo.lines(PlayChannel.current());
        if (extra.isEmpty()) return;
        try {
            lines.add("");
            lines.addAll(extra);
        } catch (UnsupportedOperationException e) {
            // an immutable column: show nothing rather than fail the frame
        }
    }
}
