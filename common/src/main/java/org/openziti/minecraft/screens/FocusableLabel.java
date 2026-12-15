package org.openziti.minecraft.screens;

import net.minecraft.client.gui.ComponentPath;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.navigation.FocusNavigationEvent;
import net.minecraft.network.chat.Component;

/**
 * A label that Tab can reach, so a keyboard player can see its tooltip. It stays inactive, as a StringWidget is, so a
 * click on it does nothing and plays no button sound; only focus navigation treats it as active.
 */
public final class FocusableLabel extends StringWidget {
    public FocusableLabel(int x, int y, int width, int height, Component message, Font font) {
        super(x, y, width, height, message, font);
    }

    @Override
    public ComponentPath nextFocusPath(FocusNavigationEvent event) {
        return this.visible && !this.isFocused() ? ComponentPath.leaf(this) : null;
    }
}
