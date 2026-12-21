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

    /**
     * Built against 1.20.x-1.21.10, this class otherwise gets a compiler bridge setColor(int) that calls
     * StringWidget.setColor, which 1.21.11 removed, so the 1.20.5-1.21.11 jar held a call that cannot link there. The
     * mod never colors this label, so the color is ignored, and every call stays inside this class. No @Override:
     * 1.21.11 and 26.x have no setColor.
     */
    public StringWidget setColor(int color) {
        return this;
    }

    @Override
    public ComponentPath nextFocusPath(FocusNavigationEvent event) {
        return this.visible && !this.isFocused() ? ComponentPath.leaf(this) : null;
    }
}
