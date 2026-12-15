package org.openziti.minecraft.compat;

import net.minecraft.client.gui.components.AbstractWidget;

/** Minecraft 26.4 and later: a widget's visible flag is protected, behind setVisible / isVisible. */
public final class Widgets {
    private Widgets() {}

    public static void setVisible(AbstractWidget w, boolean visible) {
        w.setVisible(visible);
    }

    public static boolean visible(AbstractWidget w) {
        return w.isVisible();
    }
}
