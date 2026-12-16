package org.openziti.minecraft.screens;

import it.unimi.dsi.fastutil.booleans.BooleanConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import org.openziti.minecraft.ZitiMc;
import org.openziti.minecraft.zrok2.Zrok2Client;
import org.openziti.minecraft.compat.Toasts;
import org.openziti.minecraft.zrok2.Zrok2Tokens;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** Small helpers shared by the Open to LAN, Edit Server Info and settings screens. */
public final class NetworkScreens {

    private NetworkScreens() {}

    /** A toast: its title and one short line under it. */
    public record Toast(Component title, Component body) {}

    /** Emails typed as {@code a@x.com, b@y.com}; commas, semicolons, or spaces separate them. */
    public static List<String> emails(String typed) {
        if (typed == null) return new java.util.ArrayList<>();
        return new java.util.ArrayList<>(Arrays.stream(typed.split("[,;\\s]+"))
            .map(e -> e.trim().toLowerCase(Locale.ROOT))
            .filter(e -> !e.isEmpty())
            .distinct()
            .toList());
    }

    /**
     * Enables the zrok2 environment with a token typed on a screen, in the background, and
     * says how it went. The token stays in memory only; the environment keeps its own copy.
     */
    public static void enableZrok(String token) {
        ZitiMc.setPendingAccountToken(token);
        Minecraft mc = Minecraft.getInstance();
        Thread t = new Thread(() -> {
            Toast toast;
            try {
                ZitiMc.zrokContext();
                toast = readyToast();
            } catch (Exception th) {
                String why = ZitiMc.zrok2Error() != null ? ZitiMc.zrok2Error() : th.getMessage();
                ZitiMc.LOG.warn("zrok setup failed: {}", why == null ? th.toString() : why);
                toast = failedToast(th, why == null ? th.toString() : why);
            }
            Toast shown = toast;
            mc.execute(() -> Toasts.show(mc, shown.title(), shown.body()));
        }, "zrok2-enable");
        t.setDaemon(true);
        t.start();
    }

    /** Tooltip of the zrok account token box, shown while zrok is not set up on this computer. */
    public static Component tokenTooltip() {
        return Component.literal("zrok is not enabled on this computer yet. Paste your zrok enable token here.");
    }

    /** Title and body of the toast after a typed token enabled zrok. A toast has room for one short line. */
    public static Toast readyToast() {
        return new Toast(
            Component.literal("zrok is ready"),
            Component.literal("You can join and host zrok worlds."));
    }

    /** Title and body of the toast when enabling zrok failed with no cause to read; the whole reason goes to the log. */
    public static Toast failedToast(String why) {
        return failedToast(null, why);
    }

    /**
     * As {@link #failedToast(String)}. A zrok answer of 401 or 403 anywhere in {@code cause} is a refused token,
     * whatever the message says.
     */
    public static Toast failedToast(Throwable cause, String why) {
        String w = why == null ? "" : why;
        String body;
        if (tokenRefused(cause)) {
            body = "Check the enable token.";
        } else {
            Minecraft mc = Minecraft.getInstance();
            body = mc == null || mc.font == null ? w : Ui.fit(mc.font, w, 150);
        }
        return new Toast(Component.literal("zrok setup failed"),
            Component.literal(body.isEmpty() ? "See the game log." : body));
    }

    private static boolean tokenRefused(Throwable cause) {
        for (Throwable t = cause; t != null; t = t.getCause()) {
            if (t instanceof Zrok2Client.Zrok2Exception z && (z.status() == 401 || z.status() == 403)) return true;
            if (t.getCause() == t) break;
        }
        return false;
    }

    /**
     * Asks before a new share name: friends must use the new name, and the old share stops
     * working. {@code newName} is blank when the mod will make a random one up.
     */
    public static Screen confirmNameScreen(BooleanConsumer answer, String newName, String oldName) {
        Component message = newName == null || newName.isBlank()
            ? Component.translatable("text.openziti.zrok2.confirmName.random", oldName)
            : Component.translatable("text.openziti.zrok2.confirmName.message", newName, oldName);
        return new ConfirmScreen(answer, Component.translatable("text.openziti.zrok2.confirmName.title"), message,
            Component.translatable("text.openziti.zrok2.confirmName.yes"), Component.translatable("text.openziti.zrok2.confirmName.no"));
    }

    /** Asks before deleting and remaking a share to change who can join; {@code open} is the new setting. */
    public static Screen confirmModeScreen(BooleanConsumer answer, boolean open, String token) {
        return new ConfirmScreen(answer, Component.translatable("text.openziti.zrok2.confirmMode.title"),
            Component.translatable(open ? "text.openziti.zrok2.confirmMode.open" : "text.openziti.zrok2.confirmMode.closed",
                Zrok2Tokens.name(token)),
            Component.translatable("text.openziti.zrok2.confirmMode.yes"), CommonComponents.GUI_CANCEL);
    }
}
