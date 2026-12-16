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
            String service = (String) ModApi.get(cfg, "serviceName");
            Object listening = zitiMcIfPresent("listening"); // gone in 0.5.0
            if (listening instanceof Boolean b) return b ? service : null; // a 0.4.x jar
            // 0.5.0: the listener is bound once the hosted line is the "friends can join" one, not "opening".
            Object ready = ModApi.call(ModApi.ZITI_MC, "howToJoin", ModApi.network("OPENZITI"), service);
            return Boolean.TRUE.equals(zitiMc("hostingOnOverlay")) && ready.equals(zitiMc("hostedHowToJoin"))
                ? service : null;
        } catch (Exception | LinkageError t) {
            return null;
        }
    }

    static String hostError() {
        Object e = zitiMc("zrok2Error");
        return e == null ? reflectionFailure : (String) e;
    }

    /** Why the last reflection onto the mod failed, or null. Reported as a failed check and in {@link #hostError}. */
    private static volatile String reflectionFailure;

    /**
     * ZitiMc.<method>() through reflection. When the reflection itself fails (a rename, a missing method) this
     * records a FAIL and returns null, never a value a caller could mistake for "hosting".
     */
    static Object zitiMc(String method) {
        return call(method, true);
    }

    /** Like {@link #zitiMc} for a method only older mod jars have: absent is not a failure. */
    private static Object zitiMcIfPresent(String method) {
        return call(method, false);
    }

    private static Object call(String method, boolean required) {
        try {
            return ModApi.call("ZitiMc", method);
        } catch (NoSuchMethodException t) {
            if (!required) return null;
            return failed(method, t);
        } catch (Exception | LinkageError t) {
            return failed(method, t);
        }
    }

    private static Object failed(String method, Throwable t) {
        reflectionFailure = "harness cannot reach ZitiMc." + method + "(): " + t;
        CompatChecks.record("harness-reflection", false, reflectionFailure);
        return null;
    }
}
