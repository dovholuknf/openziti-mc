package org.openziti.minecraft.net;

import org.openziti.minecraft.ZitiMc;
import org.openziti.minecraft.address.ZitiServiceAddress;
import org.openziti.minecraft.zrok2.Zrok2Tokens;

import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * Which network a server address is reached through. A saved server entry knows its network;
 * the join and ping paths register it here by address right before they resolve it, because
 * the resolver only sees the host. Addresses nobody registered (Direct Connect, entries saved
 * before the mod stored a network) are guessed from the name.
 */
public final class DialPlan {

    /** Where to dial. {@code identity} is the OpenZiti identity file, null for the default. */
    public record Target(Network network, String identity) {}

    private static final Map<String, Target> BY_HOST = new ConcurrentHashMap<>();

    /**
     * A ping resolves on the thread that registers it, so its target stays on that thread:
     * pinging another entry with the same host must not change where a pending join dials.
     */
    private static final ThreadLocal<Map.Entry<String, Target>> PING = new ThreadLocal<>();

    /** Where a server-list ping on this thread reports why it could not reach its server. */
    private static final ThreadLocal<Consumer<String>> PING_NOTES = new ThreadLocal<>();

    private DialPlan() {}

    /** Sets where pings on this thread report a failure the mod can name; null to stop. */
    public static void pingNotes(Consumer<String> sink) {
        if (sink == null) PING_NOTES.remove();
        else PING_NOTES.set(sink);
    }

    /** This thread's ping note sink, or null when the thread is not pinging the server list. */
    public static Consumer<String> pingNotes() {
        return PING_NOTES.get();
    }

    /** Records how {@code host} must be reached for the next resolve. */
    public static void register(String host, Network network, String identity) {
        if (host == null || host.isBlank() || network == null) return;
        BY_HOST.put(key(host), new Target(network, identity == null || identity.isBlank() ? null : identity));
    }

    /** Records how {@code host} must be reached for a ping resolved next on this thread. */
    public static void registerPing(String host, Network network, String identity) {
        if (host == null || host.isBlank() || network == null) {
            PING.remove();
            return;
        }
        PING.set(Map.entry(key(host), new Target(network, identity == null || identity.isBlank() ? null : identity)));
    }

    public static Target lookup(String host) {
        if (host == null || host.isBlank()) return new Target(Network.INTERNET, null);
        Map.Entry<String, Target> ping = PING.get();
        if (ping != null) {
            PING.remove();
            if (ping.getKey().equals(key(host))) return ping.getValue();
        }
        Target t = BY_HOST.get(key(host));
        return t != null ? t : new Target(guess(host), null);
    }

    /**
     * The network for an address with no saved choice: a mod-made zrok share token is zrok,
     * a dotless name is an OpenZiti service (the mod's behavior before it saved a choice),
     * everything else is Internet / LAN. Give the whole address: one with a port is never a
     * service name.
     */
    public static Network guess(String host) {
        if (host == null) return Network.INTERNET;
        String h = host.trim().toLowerCase(Locale.ROOT);
        if (h.startsWith(Zrok2Tokens.PREFIX) && Zrok2Tokens.problem(h) == null) return Network.ZROK;
        if (ZitiServiceAddress.isZitiServiceName(h)) {
            // Before the network was saved per server, zrok2 mode dialed every dotless name as a share.
            return ZitiMc.config().zrok2Mode ? Network.ZROK : Network.OPENZITI;
        }
        return Network.INTERNET;
    }

    private static String key(String host) {
        return host.trim().toLowerCase(Locale.ROOT);
    }
}
