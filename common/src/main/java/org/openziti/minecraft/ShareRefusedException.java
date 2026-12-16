package org.openziti.minecraft;

import java.io.IOException;

/**
 * The share cannot be used as asked, and the player has to act (delete it, change the setting): not a fault of
 * the game. A dedicated server logs it and runs without a listener instead of failing its start.
 */
public final class ShareRefusedException extends IOException {
    public ShareRefusedException(String message) {
        super(message);
    }
}
