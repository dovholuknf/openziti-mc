package org.openziti.minecraft.screens;

import it.unimi.dsi.fastutil.booleans.BooleanConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import org.openziti.minecraft.ZitiMc;
import org.openziti.minecraft.compat.Toasts;
import org.openziti.minecraft.zrok2.Zrok2Tokens;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** Small helpers shared by the Open to LAN, Edit Server Info and settings screens. */
public final class NetworkScreens {

    private NetworkScreens() {}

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
            Component[] toast;
            try {
                ZitiMc.zrokContext();
                toast = readyToast();
            } catch (Throwable th) {
                String why = ZitiMc.zrok2Error() != null ? ZitiMc.zrok2Error() : th.getMessage();
                ZitiMc.LOG.warn("zrok setup failed: {}", why == null ? th.toString() : why);
                toast = failedToast(why == null ? th.toString() : why);
            }
            Component[] shown = toast;
            mc.execute(() -> Toasts.show(mc, shown[0], shown[1]));
        }, "zrok2-enable");
        t.setDaemon(true);
        t.start();
    }

    /** Tooltip of the zrok account token box, shown while zrok is not set up on this computer. */
    public static Component tokenTooltip() {
        return Component.literal("zrok is not enabled on this computer yet. Paste your zrok enable token here.");
    }

    /** Title and body of the toast after a typed token enabled zrok. A toast has room for one short line. */
    public static Component[] readyToast() {
        return new Component[] {
            Component.literal("zrok is ready"),
            Component.literal("You can join and host zrok worlds."),
        };
    }

    /** Title and body of the toast when enabling zrok failed; the whole reason goes to the log. */
    public static Component[] failedToast(String why) {
        String w = why == null ? "" : why;
        String lower = w.toLowerCase(Locale.ROOT);
        String body;
        if (lower.contains("401") || lower.contains("403") || lower.contains("unauthorized")
                || lower.contains("forbidden") || lower.contains("refused")) {
            body = "Check the enable token.";
        } else {
            Minecraft mc = Minecraft.getInstance();
            body = mc == null || mc.font == null ? w : Ui.fit(mc.font, w, 150);
        }
        return new Component[] {
            Component.literal("zrok setup failed"),
            Component.literal(body.isEmpty() ? "See the game log." : body),
        };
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
