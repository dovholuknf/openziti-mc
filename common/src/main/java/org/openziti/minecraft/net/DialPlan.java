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
    public record Target(Network network, String identity, String refusal) {
        public Target(Network network, String identity) {
            this(network, identity, null);
        }
    }

    /** Why a saved entry with no network and a one-word address is not dialed: 0.4.x dialed it over OpenZiti. */
    public static final String NO_NETWORK = "This server has no Network chosen. Edit the server and pick a Network.";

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
    public static void setPingNotes(Consumer<String> sink) {
        if (sink == null) PING_NOTES.remove();
        else PING_NOTES.set(sink);
    }

    /** This thread's ping note sink, or null when the thread is not pinging the server list. */
    public static Consumer<String> pingNotes() {
        return PING_NOTES.get();
    }

    /** True on a thread that is pinging the server list, as opposed to joining. */
    public static boolean isPing() {
        return PING_NOTES.get() != null;
    }

    /** Records how {@code host} must be reached for the next resolve. */
    public static void register(String host, Network network, String identity) {
        if (host == null || host.isBlank() || network == null) return;
        register(host, new Target(network, identity == null || identity.isBlank() ? null : identity));
    }

    /** Records a ready {@link Target} for the next resolve of {@code host}. */
    public static void register(String host, Target target) {
        if (host == null || host.isBlank() || target == null) return;
        BY_HOST.put(key(host), target);
    }

    /** Records how {@code host} must be reached for a ping resolved next on this thread. */
    public static void registerPing(String host, Network network, String identity) {
        if (host == null || host.isBlank() || network == null) {
            PING.remove();
            return;
        }
        registerPing(host, new Target(network, identity == null || identity.isBlank() ? null : identity));
    }

    /** Records a ready {@link Target} for a ping resolved next on this thread. */
    public static void registerPing(String host, Target target) {
        if (host == null || host.isBlank() || target == null) {
            PING.remove();
            return;
        }
        PING.set(Map.entry(key(host), target));
    }

    /**
     * Where {@code host} must be dialed. Not a pure query: a ping registered on this thread is consumed by the
     * first call, whichever host it asks about.
     */
    public static Target take(String host) {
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
     * The network for an address with no saved choice: a mod-made zrok share token is zrok, everything else is
     * Internet / LAN. A one-word name is not guessed: see {@link #legacyRefusal}.
     */
    public static Network guess(String host) {
        if (host == null) return Network.INTERNET;
        String h = host.trim().toLowerCase(Locale.ROOT);
        if (h.startsWith(Zrok2Tokens.PREFIX) && Zrok2Tokens.problem(h) == null) return Network.ZROK;
        return Network.INTERNET;
    }

    /**
     * The target for a saved entry with no network. A one-word name (0.4.x dialed those over OpenZiti) is refused with
     * {@link #NO_NETWORK}, so the player picks a network; any other address follows {@link #guess}. Give the whole
     * address: one with a port is never a service name.
     */
    public static Target unsaved(String address, String identity) {
        Network guessed = guess(address);
        if (guessed == Network.INTERNET && address != null
                && ZitiServiceAddress.isZitiServiceName(address.trim().toLowerCase(Locale.ROOT))) {
            return new Target(Network.OPENZITI, identity, NO_NETWORK);
        }
        return new Target(guessed, identity);
    }

    /**
     * True when a server-list ping must not resolve or dial {@code target}: it carries a refusal (a one-word address
     * with no Network). The reason goes to this thread's ping note, so the list shows it.
     */
    public static boolean skipPing(Target target) {
        Consumer<String> notes = PING_NOTES.get();
        if (notes == null || target.refusal() == null) return false;
        notes.accept(target.refusal());
        return true;
    }

    /** The refusal a Target for {@code address} carries, or null. */
    public static String legacyRefusal(String address) {
        return unsaved(address, null).refusal();
    }

    private static String key(String host) {
        return host.trim().toLowerCase(Locale.ROOT);
    }
}
