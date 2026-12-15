package org.openziti.minecraft.compat;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

import java.util.function.Consumer;

/**
 * A text box for a secret (the zrok account token). The box itself only ever holds one dot per character, so drawing,
 * clicking, dragging, scrolling and copying all work on the dots; the token is kept here and handed to the responder.
 * Each edit the box makes (typing, pasting, deleting, at the cursor) is applied to the token the same way. Narration
 * says only the label.
 */
public class TokenBox extends EditBox {

    private static final char DOT = '\u2022';

    private String secret = "";
    private Consumer<String> listener;
    private boolean masking;

    public TokenBox(Font font, int x, int y, int width, int height, Component label) {
        super(font, x, y, width, height, label);
        super.setResponder(this::changed);
    }

    /** The token, not the dots {@link #getValue()} answers. */
    public String secret() {
        return secret;
    }

    @Override
    public void setResponder(Consumer<String> responder) {
        listener = responder;
    }

    @Override
    public void setValue(String value) {
        secret = value == null ? "" : value;
        show(secret.length(), secret.length());
        // The box may hold fewer characters than were given (its max length).
        if (getValue().length() < secret.length()) secret = secret.substring(0, getValue().length());
    }

    /**
     * The box changed its dots: the edit was at the cursor, which now ends what was typed or pasted (the characters
     * that are not dots) and starts where anything removed was.
     */
    private void changed(String shown) {
        if (masking) return;
        // Some versions call the responder when only the cursor moved (shift-arrow selection too): nothing was
        // edited, and redrawing would collapse the selection.
        if (shown.equals(String.valueOf(DOT).repeat(secret.length()))) return;
        int cursor = Math.min(getCursorPosition(), shown.length());
        int typed = 0;
        while (typed < cursor && shown.charAt(cursor - 1 - typed) != DOT) typed++;
        int start = cursor - typed;
        int removed = secret.length() - (shown.length() - typed);
        if (removed < 0 || start + removed > secret.length()) {
            // Not an edit at the cursor: keep what can be read.
            secret = shown.replace(String.valueOf(DOT), "");
        } else {
            secret = secret.substring(0, start) + shown.substring(start, cursor) + secret.substring(start + removed);
        }
        show(secret.length(), Math.min(cursor, secret.length()));
        if (listener != null) listener.accept(secret);
    }

    private void show(int length, int cursor) {
        masking = true;
        try {
            super.setValue(String.valueOf(DOT).repeat(length));
            setCursorPosition(cursor);
            setHighlightPos(cursor);
        } finally {
            masking = false;
        }
    }

    @Override
    protected MutableComponent createNarrationMessage() {
        return getMessage().copy();
    }
}
