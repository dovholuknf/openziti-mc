package org.openziti.minecraft.compat;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.lang.invoke.MethodHandle;

/**
 * {@code GuiGraphics.drawString} returns int up to 1.21.5 and void from 1.21.6 (same intermediary names), so a
 * direct call links to one of the two only. These look the method up by name and arguments and drop the result.
 */
public final class Gfx {
    private Gfx() {}

    private static final String G = "net/minecraft/class_332";
    private static final String FONT = "Lnet/minecraft/class_327;";
    private static final MethodHandle STRING = find("method_25303", "(" + FONT + "Ljava/lang/String;III)V");
    private static final MethodHandle COMPONENT = find("method_27535", "(" + FONT + "Lnet/minecraft/class_2561;III)V");
    private static final MethodHandle SEQUENCE = find("method_35720", "(" + FONT + "Lnet/minecraft/class_5481;III)V");

    private static MethodHandle find(String name, String desc) {
        MethodHandle h = Intermediary.handle(Intermediary.methodAnyReturn(G, name, desc));
        if (h == null) throw new IllegalStateException("GuiGraphics." + name + " not found");
        return h;
    }

    public static void drawString(GuiGraphics g, Font font, String text, int x, int y, int color) {
        call(STRING, g, font, text, x, y, color);
    }

    public static void drawString(GuiGraphics g, Font font, Component text, int x, int y, int color) {
        call(COMPONENT, g, font, text, x, y, color);
    }

    public static void drawString(GuiGraphics g, Font font, FormattedCharSequence text, int x, int y, int color) {
        call(SEQUENCE, g, font, text, x, y, color);
    }

    private static void call(MethodHandle h, Object g, Object font, Object text, int x, int y, int color) {
        try {
            Object ignored = (Object) h.invoke(g, font, text, x, y, color);
        } catch (Throwable t) {
            throw new IllegalStateException("drawString failed", t);
        }
    }
}
