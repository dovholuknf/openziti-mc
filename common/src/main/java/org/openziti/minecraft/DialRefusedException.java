package org.openziti.minecraft;

/**
 * A dial that stops before it starts: the join screen shows {@link #getMessage()}, a server-list ping shows
 * {@link #shortReason()}.
 */
public final class DialRefusedException extends IllegalStateException {
    private final String shortReason;

    public DialRefusedException(String message, String shortReason) {
        super(message);
        this.shortReason = shortReason == null ? message : shortReason;
    }

    /** A server-list ping of a zrok share this game has no access to: only a join makes an access. */
    public static DialRefusedException skippedPing() {
        String line = "Join once to see this world's status.";
        return new DialRefusedException(line, line);
    }

    public String shortReason() {
        return shortReason;
    }
}
