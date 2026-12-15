package org.openziti.minecraft.compat;

import java.nio.file.Files;
import java.nio.file.Path;

/** Hosting for a live join (either side, so no client classes here): how long to serve and what the mod hosts. */
final class Serving {
    private Serving() {}

    /** -Dopenziti.compat.serve=<file>: keep hosting until that file exists (or {@link #SERVE_MAX_MS}), then stop. */
    static Path stopFile() {
        String s = System.getProperty("openziti.compat.serve");
        return s == null || s.isBlank() ? null : Path.of(s.trim());
    }

    static final long SERVE_MAX_MS = 10 * 60 * 1000L;
    static final long HOST_TIMEOUT_MS = 2 * 60 * 1000L;

    static boolean stopRequested(long servingSince) {
        Path f = stopFile();
        return f == null || Files.exists(f) || System.currentTimeMillis() - servingSince > SERVE_MAX_MS;
    }

    /**
     * -Dopenziti.compat.network=OPENZITI: host and join on OpenZiti (identity files and a service in the run's
     * config) instead of zrok, the default.
     */
    static String network() {
        String s = System.getProperty("openziti.compat.network");
        return s == null || s.isBlank() ? "ZROK" : s.trim().toUpperCase(java.util.Locale.ROOT);
    }

    /**
     * What this game hosts, or null: the zrok share token (ZitiMc.zrok2HostedShare() through reflection), or on
     * OpenZiti the configured service once a Ziti listener is bound (ZitiMc.listening() before 0.5.0;
     * hostingOnOverlay() and the hosted "how to join" line from 0.5.0).
     */
    static String hostedShare() {
        if (!"OPENZITI".equals(network())) return (String) zitiMc("zrok2HostedShare");
        try {
            Object cfg = zitiMc("config");
            String service = (String) cfg.getClass().getField("serviceName").get(cfg);
            Object listening = zitiMc("listening");
            if (listening instanceof Boolean b) return b ? service : null; // a 0.4.x jar
            // 0.5.0: the listener is bound once the hosted line is the "friends can join" one, not "opening".
            Class<?> network = Class.forName("org.openziti.minecraft.net.Network");
            @SuppressWarnings({"unchecked", "rawtypes"})
            Object openziti = Enum.valueOf((Class) network, "OPENZITI");
            Object ready = Class.forName("org.openziti.minecraft.ZitiMc").getMethod("howToJoin", network, String.class)
                .invoke(null, openziti, service);
            return Boolean.TRUE.equals(zitiMc("hostingOnOverlay")) && ready.equals(zitiMc("hostedHowToJoin"))
                ? service : null;
        } catch (Throwable t) {
            return null;
        }
    }

    static String hostError() {
        return (String) zitiMc("zrok2Error");
    }

    private static Object zitiMc(String method) {
        try {
            return Class.forName("org.openziti.minecraft.ZitiMc").getMethod(method).invoke(null);
        } catch (Throwable t) {
            return "error: " + t;
        }
    }
}
