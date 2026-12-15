package org.openziti.minecraft.screens;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;

/** Minecraft 26.4 and later: extractRenderState(graphics); the mouse and frame time are on the graphics. */
final class HostWorldScreenImpl extends HostWorldScreen {
    HostWorldScreenImpl(Screen parent) {
        super(parent);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g) {
        super.extractRenderState(g);
        zitimc$draw(g);
    }
}
