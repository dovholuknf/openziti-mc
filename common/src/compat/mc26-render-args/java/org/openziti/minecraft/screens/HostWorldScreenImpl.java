package org.openziti.minecraft.screens;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;

/** Minecraft 26.1 to 26.3: extractRenderState(graphics, mouseX, mouseY, partialTick). */
final class HostWorldScreenImpl extends HostWorldScreen {
    HostWorldScreenImpl(Screen parent) {
        super(parent);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(g, mouseX, mouseY, partialTick);
        zitimc$draw(g);
    }
}
