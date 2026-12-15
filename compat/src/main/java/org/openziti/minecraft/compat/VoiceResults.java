package org.openziti.minecraft.compat;

import java.util.concurrent.atomic.AtomicInteger;

/** What {@link VoiceProbe} saw. No Simple Voice Chat types, so the probe loads this without that mod. */
final class VoiceResults {
    /** Received frames that count as voice getting through; a few may be lost at the start. */
    static final int ENOUGH = 50;
    /** How long a client waits for voice after it is in the world. */
    static final int WAIT_TICKS = 20 * 90;

    static final AtomicInteger RECEIVED = new AtomicInteger();
    static volatile boolean connected;
    /** Joiner only: whether its voice went through the share's tunnel rather than plain UDP. */
    static volatile Boolean overTunnel;

    private VoiceResults() {}

    /** -Dopenziti.compat.voice=true: Simple Voice Chat is installed and must carry voice. */
    static boolean enabled() {
        return Boolean.getBoolean("openziti.compat.voice");
    }

    /** This game joins a share (the host's own client talks to its server locally, not through the tunnel). */
    static boolean joining() {
        return LiveJoinProbe.share() != null;
    }

    static boolean done() {
        return connected && RECEIVED.get() >= ENOUGH && (!joining() || overTunnel != null);
    }

    /** Records what did not happen. */
    static void recordMissing() {
        if (!connected) CompatChecks.record("voice-connected", false, "Simple Voice Chat never connected");
        if (joining() && overTunnel == null) {
            CompatChecks.record("voice-over-tunnel", false, "voice never connected through the tunnel");
        }
        int n = RECEIVED.get();
        if (n < ENOUGH) CompatChecks.record("voice-audio-in", false, "only " + n + " of " + ENOUGH + " sound frames");
    }
}
