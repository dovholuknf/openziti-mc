package org.openziti.minecraft.voice.svc;

import org.openziti.minecraft.ModLog;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.net.SocketAddress;
import java.util.Map;

/**
 * What Simple Voice Chat's API does not tell: which addresses hold a connected player, and the keep-alive interval.
 * Read by reflection from Simple Voice Chat's server ({@code Voicechat.SERVER.getServer().getConnections()}) and
 * config ({@code Voicechat.SERVER_CONFIG.keepAlive}), as in 2.x. Answers null when those are not there, and the
 * caller falls back.
 */
final class SvcInternals {

    /** Simple Voice Chat's default keep-alive. */
    static final long DEFAULT_KEEP_ALIVE_MS = 1000;
    /** Simple Voice Chat drops a player that answered no keep-alive for this many intervals. */
    static final int KEEP_ALIVES_MISSED = 10;

    private static volatile boolean warned;
    private static Field server;
    private static Field serverConfig;
    private static boolean resolved;

    private SvcInternals() {}

    private static synchronized boolean resolve() {
        if (!resolved) {
            resolved = true;
            try {
                Class<?> voicechat = Class.forName("de.maxhenkel.voicechat.Voicechat", false,
                    SvcInternals.class.getClassLoader());
                server = voicechat.getField("SERVER");
                serverConfig = voicechat.getField("SERVER_CONFIG");
            } catch (Exception | LinkageError t) {
                warn(t);
            }
        }
        return server != null;
    }

    /** Simple Voice Chat's running voice server ({@code Voicechat.SERVER.getServer()}); null when none or unreadable. */
    private static Object voiceServer() throws Exception {
        if (!resolve()) return null;
        Object events = server.get(null);
        return events == null ? null : call(events, "getServer");
    }

    /** The socket Simple Voice Chat's voice server uses; null when no server runs or it cannot be read. */
    static Object serverSocket() {
        try {
            Object voiceServer = voiceServer();
            return voiceServer == null ? null : call(voiceServer, "getSocket");
        } catch (Exception | LinkageError t) {
            warn(t);
            return null;
        }
    }

    /** Stops Simple Voice Chat's voice server; false when there is none or it cannot be stopped. */
    static boolean stopServer() {
        try {
            Object voiceServer = voiceServer();
            if (voiceServer == null) return false;
            call(voiceServer, "close");
            return true;
        } catch (Exception | LinkageError t) {
            warn(t);
            return false;
        }
    }

    /** True when a connected player's voice comes from {@code address}; null when that cannot be read. */
    static Boolean playerConnected(SocketAddress address) {
        if (!resolve()) return null;
        try {
            Object events = server.get(null);
            if (events == null) return false;
            Object voiceServer = call(events, "getServer");
            if (voiceServer == null) return false;
            Object connections = call(voiceServer, "getConnections");
            if (!(connections instanceof Map<?, ?> map)) return null;
            for (Object connection : map.values()) {
                if (address.equals(call(connection, "getAddress"))) return true;
            }
            return false;
        } catch (Exception | LinkageError t) {
            warn(t);
            return null;
        }
    }

    /** How long Simple Voice Chat itself keeps a silent player: its keep-alive times the misses it allows. */
    static long silentPlayerMs() {
        long keepAlive = DEFAULT_KEEP_ALIVE_MS;
        if (resolve() && serverConfig != null) {
            try {
                Object config = serverConfig.get(null);
                Object entry = config.getClass().getField("keepAlive").get(config);
                Object value = call(entry, "get");
                if (value instanceof Number n && n.longValue() > 0) keepAlive = n.longValue();
            } catch (Exception | LinkageError t) {
                warn(t);
            }
        }
        return keepAlive * KEEP_ALIVES_MISSED;
    }

    private static Object call(Object target, String method) throws Exception {
        Method m = target.getClass().getMethod(method);
        // The runtime class may be a non-public implementation of a public method.
        m.setAccessible(true);
        return m.invoke(target);
    }

    private static void warn(Throwable t) {
        if (warned) return;
        warned = true;
        ModLog.LOG.warn("Cannot read Simple Voice Chat's players or keep-alive ({}); voice tunnels use defaults",
            t.toString());
    }
}
