package org.openziti.minecraft.net;

import org.openziti.ZitiContext;
import org.openziti.minecraft.address.ZitiSocketAddress;

/**
 * What one dial carries between the two Netty calls {@code ConnectionMixin} replaces on the thread that
 * runs {@code Connection.connect}: the address it was given, and the context leased for it.
 */
public final class DialScope {
    private DialScope() {}

    private static final ThreadLocal<ZitiSocketAddress> SERVICE = new ThreadLocal<>();
    private static final ThreadLocal<ZitiContext> CONTEXT = new ThreadLocal<>();

    /** This thread's dial is to {@code address}, or to nothing overlay when null. */
    public static void begin(ZitiSocketAddress address) {
        if (address == null) SERVICE.remove();
        else SERVICE.set(address);
    }

    /** The overlay address this thread is dialing, or null for a plain connect. */
    public static ZitiSocketAddress service() {
        return SERVICE.get();
    }

    /** Keeps the leased context; returns the one it replaces, which the caller releases. */
    public static ZitiContext lease(ZitiContext ctx) {
        ZitiContext previous = CONTEXT.get();
        CONTEXT.set(ctx);
        return previous;
    }

    /** The leased context, handed over: it is no longer kept here. */
    public static ZitiContext takeContext() {
        ZitiContext ctx = CONTEXT.get();
        CONTEXT.remove();
        return ctx;
    }

    /** The dial is over on this thread. */
    public static void end() {
        SERVICE.remove();
    }
}
