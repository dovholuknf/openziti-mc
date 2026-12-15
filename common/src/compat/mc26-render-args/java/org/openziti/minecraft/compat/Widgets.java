package org.openziti.minecraft.compat;

import net.minecraft.client.gui.components.AbstractWidget;

/** Minecraft 26.1 to 26.3: a widget's visible flag is a public field. */
public final class Widgets {
    private Widgets() {}

    public static void setVisible(AbstractWidget w, boolean visible) {
        w.visible = visible;
    }

    public static boolean visible(AbstractWidget w) {
        return w.visible;
    }
}
