package org.openziti.minecraft.net;

import org.openziti.minecraft.ModLog;
import org.openziti.minecraft.zrok2.Zrok2Tokens;
import io.netty.channel.Channel;
import io.netty.channel.ChannelId;
import io.netty.util.AttributeKey;
import org.openziti.minecraft.address.ZitiSocketAddress;
import org.openziti.netty.ZitiChannel;
import org.openziti.netty.ZitiServerChannel;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What the F3 screen and the pause menu know about this game's Ziti connection: the dial this client is connected
 * through, and the listener this game hosts. Nothing is held for plain TCP.
 *
 * <p>A dial is kept on its own Netty channel, not in one global slot: server-list pings dial too, and one still in
 * flight after a join starts must not relabel the game's connection. Callers pass the play connection's channel.
 *
 * <p>Router details come from {@code org.openziti.ZitiRouters}, which only the patched 0.36.1 SDK has; it is called by
 * reflection so the 0.28.1 band (1.20-1.20.4) compiles and runs, and shows the lines it can.
 */
public final class ConnectionInfo {
    private ConnectionInfo() {}

    private record Link(Network network, String service, Channel channel) {}

    private static final AttributeKey<Link> DIAL = AttributeKey.valueOf("openziti:dial");

    private static volatile Link host;

    private static final long CACHE_MS = 1000;
    private static boolean loggedFailure;
    private static volatile long cachedAt;
    // The id, not the channel: a closed channel holds its Ziti context until F3 renders again.
    private static volatile ChannelId cachedFor;
    private static volatile List<String> cached = List.of();

    /** The client dialed {@code address} through {@code channel}. */
    public static void clientDial(ZitiSocketAddress address, Channel channel) {
        channel.attr(DIAL).set(new Link(address.getNetwork(), address.getServiceName(), channel));
    }

    /** The Ziti dial behind the play connection's {@code channel}, while it is up; null for TCP and in-memory. */
    private static Link client(Channel play) {
        if (play == null || !play.isActive()) return null;
        return play.attr(DIAL).get();
    }

    /** The integrated or dedicated server listens on {@code service} through {@code channel}. */
    public static void hosted(Network network, String service, Channel channel) {
        host = new Link(network, service, channel);
    }

    public static void hostStopped() {
        host = null;
    }

    /** True while the play connection on {@code play} goes through Ziti. */
    public static boolean clientConnected(Channel play) {
        return client(play) != null;
    }

    /**
     * Which Ziti network carries this game: {@code hosting} is false for a client connected through a share or service,
     * true for a world this game hosts on one. {@link #what()} is "share X" or "service X".
     */
    public record Carrier(boolean hosting, Network network, String service) {
        public String what() {
            return kind(network) + (network == Network.ZROK ? Zrok2Tokens.name(service) : service);
        }

        /** "zrok" / "OpenZiti", as on the screen the player picked it on. */
        public String label() {
            return hosting ? network.hostLabel : network.joinLabel;
        }
    }

    /**
     * The play connection on {@code play} first, then a world this game hosts. Null for plain TCP and single player.
     */
    public static Carrier carrier(Channel play) {
        Link c = client(play);
        if (c != null) return new Carrier(false, c.network(), c.service());
        Link h = host;
        if (h != null && h.channel().isOpen()) return new Carrier(true, h.network(), h.service());
        return null;
    }

    private static String kind(Network network) {
        return network == Network.ZROK ? "share " : "service ";
    }

    /** The F3 lines for the play connection on {@code play}: none for plain TCP. At most five, cached for a second. */
    public static List<String> lines(Channel play) {
        long now = System.currentTimeMillis();
        ChannelId id = play == null ? null : play.id();
        if (now - cachedAt < CACHE_MS && Objects.equals(cachedFor, id)) return cached;
        List<String> out = new ArrayList<>();
        try {
            Link c = client(play);
            if (c != null) clientLines(c, out);
            Link h = host;
            if (h != null && h.channel().isOpen()) hostLines(h, out);
        } catch (RuntimeException | LinkageError t) {
            // Seen on every frame the F3 screen is open; the first one is enough.
            if (!loggedFailure) ModLog.LOG.debug("F3 connection lines failed", t);
            loggedFailure = true;
            out.clear();
        }
        cached = out;
        cachedFor = id;
        cachedAt = now;
        return out;
    }

    private static void clientLines(Link c, List<String> out) {
        out.add("[Ziti] " + c.network().joinLabel + " " + kind(c.network()) + c.service());
        if (!(c.channel() instanceof ZitiChannel zc)) return;
        Object entry = Routers.entry(zc.getPeer());
        if (entry != null) {
            long ms = Routers.latency(entry);
            String address = Routers.address(entry);
            String region = region(address);
            out.add("[Ziti] Entry router: " + (ms < 0 ? "latency unknown" : ms + " ms")
                + (region == null ? "" : " (" + region + ")"));
            out.add("[Ziti]   " + bare(address));
        } else if (Routers.available()) {
            out.add("[Ziti] Entry router: connecting");
        }
    }

    private static void hostLines(Link h, List<String> out) {
        out.add("[Ziti] Hosting " + h.network().hostLabel + " " + kind(h.network()) + h.service());
        if (!(h.channel() instanceof ZitiServerChannel sc)) return;
        Object routers = Routers.bound(sc.getCh());
        if (!(routers instanceof List<?> list)) return;
        if (list.isEmpty()) {
            out.add("[Ziti] Terminators: none yet");
            return;
        }
        out.add("[Ziti] Terminators on " + list.size() + " router" + (list.size() == 1 ? "" : "s") + ":");
        int shown = 0;
        for (Object r : list) {
            if (shown++ == 2) {
                out.add("[Ziti]   +" + (list.size() - 2) + " more");
                break;
            }
            out.add("[Ziti]   " + describe(Routers.address(r), Routers.latency(r)));
        }
    }

    private static final Pattern REGION = Pattern.compile(
        "(?:^|[.-])((?:us|eu|ap|sa|ca|me|af|il|mx)(?:-[a-z]+)+-\\d)(?=[.-]|$)");

    /** The AWS region a router hostname shows ({@code ec2-1-2-3-4.us-west-1.compute...}), or null. */
    static String region(String address) {
        if (address == null) return null;
        String host = address;
        int colon = host.lastIndexOf(':');
        if (colon > 0) host = host.substring(0, colon);
        Matcher m = REGION.matcher(host);
        return m.find() ? m.group(1) : null;
    }

    /** The router address without its {@code tls://} scheme. */
    static String bare(String address) {
        if (address == null) return "?";
        int scheme = address.indexOf("://");
        return scheme < 0 ? address : address.substring(scheme + 3);
    }

    /** Latency first, so a long address that runs off the screen hides the least. */
    static String describe(String address, long latencyMs) {
        String region = region(address);
        return (latencyMs < 0 ? "? ms " : latencyMs + " ms ") + bare(address)
            + (region == null ? "" : " (" + region + ")");
    }

    /** Reflection onto {@code org.openziti.ZitiRouters}, present only in the patched SDK. */
    private static final class Routers {
        private static final Class<?> API;
        private static final Method ENTRY, BOUND, ADDRESS, LATENCY;

        static {
            Class<?> api = null;
            Method entry = null, bound = null, address = null, latency = null;
            try {
                api = Class.forName("org.openziti.ZitiRouters", true, ConnectionInfo.class.getClassLoader());
                Class<?> router = Class.forName("org.openziti.ZitiRouters$Router", true, ConnectionInfo.class.getClassLoader());
                entry = api.getMethod("entryRouter", Object.class);
                bound = api.getMethod("boundRouters", Object.class);
                address = router.getMethod("getAddress");
                latency = router.getMethod("getLatencyMs");
            } catch (ReflectiveOperationException | LinkageError t) {
                // 26.x bundles the upstream SDK, which has no ZitiRouters: no router lines, by design.
                ModLog.LOG.debug("No ZitiRouters API: {}", t.toString());
                api = null;
            }
            API = api;
            ENTRY = entry;
            BOUND = bound;
            ADDRESS = address;
            LATENCY = latency;
        }

        static boolean available() {
            return API != null;
        }

        static Object entry(Object connection) {
            return call(ENTRY, connection);
        }

        static Object bound(Object server) {
            return call(BOUND, server);
        }

        private static Object call(Method m, Object arg) {
            if (API == null) return null;
            try {
                return m.invoke(null, arg);
            } catch (ReflectiveOperationException | RuntimeException t) {
                ModLog.LOG.debug("ZitiRouters call failed: {}", t.toString());
                return null;
            }
        }

        static String address(Object router) {
            try {
                return (String) ADDRESS.invoke(router);
            } catch (Exception | LinkageError t) {
                return null;
            }
        }

        static long latency(Object router) {
            try {
                return (Long) LATENCY.invoke(router);
            } catch (Exception | LinkageError t) {
                return -1;
            }
        }
    }
}
