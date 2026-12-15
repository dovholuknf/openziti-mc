package org.openziti.minecraft.compat;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;

import java.lang.reflect.Method;

/**
 * 26.x: the mod hosts from its own Host World screen, opened by a button it adds to the pause menu. The probe checks
 * the button is there, then opens the screen the way the button does, on OpenZiti and zrok (the only two it offers).
 */
final class LanScreens {
    private static final String HOST_WORLD = "org.openziti.minecraft.screens.HostWorldScreen";

    private LanScreens() {}

    static Screen open(Minecraft mc) throws Exception {
        PauseScreen pause = new PauseScreen(true);
        Screens.open(mc, pause);
        boolean found = false;
        for (var child : pause.children()) {
            if (child instanceof AbstractWidget w && w.getMessage().getString().contains("OpenZiti / zrok")) found = true;
        }
        CompatChecks.record("pause-host-button", found, found ? "on the pause menu" : "no Host on OpenZiti / zrok button");
        return (Screen) Class.forName(HOST_WORLD).getMethod("create", Screen.class).invoke(null, pause);
    }

    static Object[] networks() throws Exception {
        Class<?> network = Class.forName("org.openziti.minecraft.net.Network");
        Method valueOf = network.getMethod("valueOf", String.class);
        return new Object[] {valueOf.invoke(null, "OPENZITI"), valueOf.invoke(null, "ZROK")};
    }

    /** Fills the config the screen reads, opens it fresh on zrok and presses Start, as a player would. */
    static void host(Minecraft mc, Screen ignored, String shareName) throws Exception {
        hostOn(mc, "ZROK", shareName);
    }

    /** Start pressed on OpenZiti (the config's identityPath, serviceName = name); no zrok fields. */
    static void startOpenZiti(Minecraft mc, String name) throws Exception {
        hostOn(mc, "OPENZITI", name);
    }

    private static void hostOn(Minecraft mc, String networkName, String shareName) throws Exception {
        Class<?> zitiMc = Class.forName("org.openziti.minecraft.ZitiMc");
        Class<?> network = Class.forName("org.openziti.minecraft.net.Network");
        Object zrok = network.getMethod("valueOf", String.class).invoke(null, networkName);
        Object cfg = zitiMc.getMethod("config").invoke(null);
        cfg.getClass().getField("lanNetwork").set(cfg, network.getField("id").get(zrok));
        cfg.getClass().getField(networkName.equals("ZROK") ? "zrok2ShareName" : "serviceName").set(cfg, shareName);
        cfg.getClass().getField("zrok2ShareOpen").set(cfg, false);
        cfg.getClass().getField("zrok2AccessGrants").set(cfg, new java.util.ArrayList<String>());
        // The harness's players are offline dev accounts, which an online-mode host turns away ("Invalid session").
        mc.getSingleplayerServer().setUsesAuthentication(false);
        Screen screen = (Screen) Class.forName(HOST_WORLD).getMethod("create", Screen.class)
            .invoke(null, new PauseScreen(true));
        Screens.open(mc, screen);
        NetworkScreensProbe.selectNetwork(screen, zrok, "zitimc$layout");
        Method press = null;
        for (Class<?> c = screen.getClass(); c != null && press == null; c = c.getSuperclass()) {
            try {
                press = c.getDeclaredMethod("zitimc$pressStart");
            } catch (NoSuchMethodException ignoredToo) {
            }
        }
        if (press == null) throw new IllegalStateException("HostWorldScreen has no zitimc$pressStart");
        press.setAccessible(true);
        press.invoke(screen);
        CompatChecks.LOG.info("compat lan-host: pressed Start on the Host World screen for {}", shareName);
    }
}
