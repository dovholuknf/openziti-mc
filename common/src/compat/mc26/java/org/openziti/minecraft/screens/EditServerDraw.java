package org.openziti.minecraft.screens;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;

import java.util.function.Consumer;

/** Minecraft 26.x: Add Server's drawing, which the per-band render mixin calls; {@code widget} draws one widget. */
public interface EditServerDraw {
    void zitimc$draw(GuiGraphicsExtractor g, Consumer<AbstractWidget> widget);
}
