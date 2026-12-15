package org.openziti.minecraft.compat;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.ShareToLanScreen;

/** Before 26.x: hosting is vanilla's Open to LAN screen with the mod's network row mixed in. */
final class LanScreens {
    private LanScreens() {}

    static Screen open(Minecraft mc) {
        return new ShareToLanScreen(new PauseScreen(true));
    }

    static Object[] networks() throws Exception {
        return NetworkScreensProbe.networks();
    }

    static void host(Minecraft mc, Screen screen, String shareName) throws Exception {
        Screens.open(mc, null);
        LiveJoinProbe.hostLan(mc, shareName);
    }

    static void startOpenZiti(Minecraft mc, String name) throws Exception {
        LiveJoinProbe.hostLan(mc, name);
    }
}
