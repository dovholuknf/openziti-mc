package org.openziti.minecraft.compat;

import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/**
 * What vanilla's ServerConnectionListener.startTcpServerListener added to its listener list in this game, seen by
 * ServerListenersMixin. A TCP listener that is bound and closed again within publishServer is still recorded here,
 * which a connect from outside can miss.
 */
public final class Listeners {
    private Listeners() {}

    private static final AtomicInteger SEEN = new AtomicInteger();
    private static final AtomicReference<String> TCP = new AtomicReference<>();

    /** Called by the mixin for every listener the server keeps; {@code local} is its channel's bound address. */
    public static void added(SocketAddress local, String channelClass) {
        SEEN.incrementAndGet();
        if (local instanceof InetSocketAddress inet) {
            TCP.compareAndSet(null, channelClass + " bound " + inet);
        }
    }

    /** How many listeners the server added; 0 means the hook did not see any (or did not apply). */
    public static int seen() {
        return SEEN.get();
    }

    /** The first TCP listener the server bound, or null. */
    public static String tcp() {
        return TCP.get();
    }
}
