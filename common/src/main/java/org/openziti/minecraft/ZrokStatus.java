package org.openziti.minecraft;

/**
 * The last thing that went wrong setting zrok up or making an access, kept for the screens that show a status line
 * (Mod Menu, the host screens). A dial or host start that fails carries its own reason in its exception; this is only
 * what a screen that was not part of that call can still read.
 */
final class ZrokStatus {
    private ZrokStatus() {}

    private static volatile String lastError;

    static String lastError() {
        return lastError;
    }

    static void failed(String message) {
        lastError = message;
    }

    static void cleared() {
        lastError = null;
    }
}
