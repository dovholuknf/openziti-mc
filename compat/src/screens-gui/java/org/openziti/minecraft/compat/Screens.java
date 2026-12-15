package org.openziti.minecraft.compat;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;

/** Screen access from 26.2: the screen and the loading overlay moved to Minecraft.gui. */
final class Screens {
    private Screens() {}

    static Screen current(Minecraft mc) {
        return mc.gui.screen();
    }

    static void open(Minecraft mc, Screen screen) {
        mc.gui.setScreen(screen);
    }

    static boolean loading(Minecraft mc) {
        return mc.gui.overlay() != null;
    }
}
