package org.openziti.minecraft.compat;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * The current screen and the chat. Minecraft 26.x moved both (26.2: Minecraft.gui), so 26.x modules replace this class
 * from a common/src/compat dir; up to 1.21.11 these are the calls the mod always made.
 */
public final class ClientUi {
    private ClientUi() {}

    public static Screen screen(Minecraft mc) {
        return mc.screen;
    }

    public static void setScreen(Minecraft mc, Screen screen) {
        mc.setScreen(screen);
    }

    /** A line in the chat, from the client itself. */
    public static void chat(Minecraft mc, Component message) {
        mc.gui.getChat().addMessage(message);
    }
}
