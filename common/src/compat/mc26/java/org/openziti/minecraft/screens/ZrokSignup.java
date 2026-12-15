package org.openziti.minecraft.screens;

import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.openziti.minecraft.ZitiMc;
import org.openziti.minecraft.zrok2.Zrok2Environment;

import java.net.URI;

/**
 * Minecraft 26.x copy of the "Get a zrok account" button: 26.x ships named classes, so vanilla's link screen is called
 * directly ({@code ConfirmLinkScreen.confirmLinkNow(Screen, URI)} asks, then opens the browser). Only for zrok.io.
 */
public final class ZrokSignup {
    private ZrokSignup() {}

    public static final String URL = "https://myzrok.io/";

    /** True when the mod talks to zrok.io, the endpoint {@code /enable} would use; see the common copy. */
    public static boolean offered() {
        String s = Zrok2Environment.resolveApiEndpoint(ZitiMc.config().zrok2ApiEndpoint, ZitiMc.zrok2Root()).trim();
        while (s.endsWith("/")) s = s.substring(0, s.length() - 1);
        return s.equalsIgnoreCase(Zrok2Environment.DEFAULT_API_ENDPOINT);
    }

    public static Button button(int x, int width, Screen back) {
        return Button.builder(Component.literal("Get a zrok account"), b -> open(back)).bounds(x, 0, width, 20).build();
    }

    private static void open(Screen back) {
        try {
            ConfirmLinkScreen.confirmLinkNow(back, URI.create(URL));
        } catch (RuntimeException e) {
            ZitiMc.LOG.warn("Cannot show the link screen; open {} in a browser: {}", URL, e.toString());
        }
    }
}
