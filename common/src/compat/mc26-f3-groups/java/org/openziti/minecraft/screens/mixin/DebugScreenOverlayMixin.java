package org.openziti.minecraft.screens.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.DebugScreenOverlay;
import net.minecraft.client.gui.components.debug.DebugColumn;
import net.minecraft.client.gui.components.debug.DebugGroupContents;
import org.openziti.minecraft.net.ConnectionInfo;
import org.openziti.minecraft.screens.PlayChannel;
import org.openziti.minecraft.screens.ZitiDebugGroup;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.ArrayList;
import java.util.List;

/**
 * Minecraft 26.4: F3 is built from groups (DebugGroupContents) laid out in two DebugColumns, with no per-column line
 * list any more. The first {@code DebugColumn.add} in {@code extractRenderState} puts the default left group on the
 * left column; right after it, the Ziti lines go in as a group of their own. Nothing is added for plain TCP.
 */
@Mixin(DebugScreenOverlay.class)
public abstract class DebugScreenOverlayMixin {

    @WrapOperation(method = "extractRenderState", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/gui/components/debug/DebugColumn;add(Lnet/minecraft/client/gui/components/debug/DebugGroupContents;Lnet/minecraft/client/gui/GuiGraphicsExtractor;Lnet/minecraft/client/gui/Font;I)V",
        ordinal = 0))
    private void openziti$zitiGroup(DebugColumn column, DebugGroupContents contents, GuiGraphicsExtractor graphics,
                                    Font font, int width, Operation<Void> original) {
        original.call(column, contents, graphics, font, width);
        List<String> extra = ConnectionInfo.lines(PlayChannel.current());
        if (extra.isEmpty()) return;
        try {
            original.call(column, new DebugGroupContents(ZitiDebugGroup.INSTANCE, new ArrayList<>(extra), new ArrayList<>(),
                new ArrayList<>()), graphics, font, width);
        } catch (RuntimeException e) {
            // show nothing rather than fail the frame
        }
    }
}
