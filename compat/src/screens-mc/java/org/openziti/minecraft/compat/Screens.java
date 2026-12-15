package org.openziti.minecraft.compat;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;

/** Screen access up to 26.1: the screen and the loading overlay live on Minecraft itself. */
final class Screens {
    private Screens() {}

    static Screen current(Minecraft mc) {
        return mc.screen;
    }

    static void open(Minecraft mc, Screen screen) {
        mc.setScreen(screen);
    }

    static boolean loading(Minecraft mc) {
        return mc.getOverlay() != null;
    }
}
