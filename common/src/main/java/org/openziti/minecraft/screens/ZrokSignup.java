package org.openziti.minecraft.screens;

import it.unimi.dsi.fastutil.booleans.BooleanConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.openziti.minecraft.ZitiMc;
import org.openziti.minecraft.compat.ClientUi;
import org.openziti.minecraft.compat.Intermediary;
import org.openziti.minecraft.zrok2.Zrok2Environment;

import java.lang.reflect.Method;
import java.net.URI;

/**
 * The "Get a zrok account" button beside the account token box. Only for zrok.io: a
 * self-hosted zrok has its own way to make accounts.
 */
public final class ZrokSignup {
    private ZrokSignup() {}

    public static final String URL = "https://myzrok.io/";

    /**
     * True when the mod talks to zrok.io, where {@link #URL} makes accounts. Uses the endpoint
     * {@code /enable} would use (the mod setting, {@code ZROK2_API_ENDPOINT}, the zrok2 CLI's
     * config.json), so a self-hosted zrok never sends players to zrok.io for a token.
     */
    public static boolean offered() {
        String s = Zrok2Environment.resolveApiEndpoint(ZitiMc.config().zrok2ApiEndpoint, ZitiMc.zrok2Root()).trim();
        while (s.endsWith("/")) s = s.substring(0, s.length() - 1);
        return s.equalsIgnoreCase(Zrok2Environment.DEFAULT_API_ENDPOINT);
    }

    public static Button button(int x, int width, Screen back) {
        return Button.builder(Component.literal("Get a zrok account"), b -> open(back)).bounds(x, 0, width, 20).build();
    }

    /**
     * Asks with vanilla's link screen, then opens the browser. Where the game is obfuscated
     * (up to 1.21.11) both are found by intermediary name (ConfirmLinkScreen,
     * Util.getPlatform().openUri): their named signatures change inside a band, the
     * intermediary ones do not. 26.x ships named classes; there
     * {@code ConfirmLinkScreen.confirmLinkNow(Screen, URI)} asks and opens the link itself.
     */
    private static void open(Screen back) {
        Minecraft mc = Minecraft.getInstance();
        try {
            Class<?> screen = Intermediary.cls("net/minecraft/class_407");
            if (screen == null) {
                Class.forName("net.minecraft.client.gui.screens.ConfirmLinkScreen")
                    .getMethod("confirmLinkNow", Screen.class, URI.class).invoke(null, back, URI.create(URL));
                return;
            }
            BooleanConsumer answer = yes -> {
                if (yes) openUri();
                ClientUi.setScreen(mc, back);
            };
            Object confirm = screen.getConstructor(BooleanConsumer.class, String.class, boolean.class)
                .newInstance(answer, URL, true);
            ClientUi.setScreen(mc, (Screen) confirm);
        } catch (ReflectiveOperationException | RuntimeException e) {
            ZitiMc.LOG.warn("Cannot show the link screen; open {} in a browser: {}", URL, e.toString());
        }
    }

    private static void openUri() {
        try {
            Method platform = Intermediary.method("net/minecraft/class_156", "method_668",
                "()Lnet/minecraft/class_156$class_158;");
            Method openUri = Intermediary.method("net/minecraft/class_156$class_158", "method_670",
                "(Ljava/lang/String;)V");
            if (platform == null || openUri == null) throw new IllegalStateException("no Util.getPlatform().openUri");
            openUri.invoke(platform.invoke(null), URL);
        } catch (ReflectiveOperationException | RuntimeException e) {
            ZitiMc.LOG.warn("Cannot open a browser; open {} by hand: {}", URL, e.toString());
        }
    }
}
