package org.openziti.minecraft.screens;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.Font;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/**
 * The look every screen of the mod shares: vanilla widgets, vanilla label gray, and one set of colours and gaps, so
 * Add Server, Open to LAN and the settings screen read as one design.
 */
public final class Ui {
    private Ui() {}

    // ARGB: from 1.21.6 a colour with no alpha draws nothing.

    /** Screen titles and values the player typed or picked. */
    public static final int WHITE = 0xFFFFFFFF;
    /** Text typed in a box, vanilla's EditBox colour with alpha. */
    public static final int TEXT = 0xFFE0E0E0;
    /** Field labels, as vanilla draws "Server Name". */
    public static final int LABEL = 0xFFA0A0A0;
    /** One-line hints under a field. */
    public static final int HINT = 0xFF909090;
    /** Something is wrong and blocks the button. */
    public static final int RED = 0xFFFF5555;
    /** Working on it, or needs the player. */
    public static final int YELLOW = 0xFFFFFF55;
    /** Works. */
    public static final int GREEN = 0xFF55FF55;

    /** Height of a vanilla button or text box. */
    public static final int ROW = 20;
    /** From a label above a field to the field. */
    public static final int LABEL_GAP = 12;
    /** Between two rows of one group. */
    public static final int GAP = 4;
    /** Height of one line of text. */
    public static final int LINE = 10;

    /** A gray hint with the part friends must type in yellow, such as {@code Friends join with Share Name my-world}. */
    public static Component hint(String before, String value, String after) {
        MutableComponent c = Component.literal(before).withStyle(s -> s.withColor(HINT & 0xFFFFFF));
        if (value != null && !value.isEmpty()) c.append(Component.literal(value).withStyle(ChatFormatting.YELLOW));
        if (after != null && !after.isEmpty()) c.append(Component.literal(after).withStyle(s -> s.withColor(HINT & 0xFFFFFF)));
        return c;
    }

    public static Component colored(String text, int color) {
        return Component.literal(text).withStyle(s -> s.withColor(color & 0xFFFFFF));
    }

    /** Cuts {@code text} to {@code width}, ending in "...". */
    public static String fit(Font font, String text, int width) {
        if (font.width(text) <= width) return text;
        return font.plainSubstrByWidth(text, Math.max(0, width - font.width("..."))) + "...";
    }
}
