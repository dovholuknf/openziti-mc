package org.openziti.minecraft;

import org.openziti.Ziti;
import org.openziti.ZitiContext;
import org.openziti.minecraft.identity.FileIdentityProvider;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.function.Supplier;

/**
 * Who is using each ZitiContext: a hosted listener, or a connection from its dial until it closes. A reload retires
 * the zrok context, and a retired context is removed from the SDK only when its last user lets go.
 *
 * <p>Everything here is guarded by {@code LEASE_LOCK}, not {@code ZitiMc.class}, so a Netty thread closing a
 * connection never waits on a context warm-up. {@code RETIRED} is weak so it outlives the removal and a late lease on
 * a removed context is refused. Lock order is unchanged from ZitiMc: this lock comes after ZROK_LOCK and
 * SETTINGS_LOCK, and before {@link FileIdentityProvider#SDK_LOCK}, which only the remover thread takes.
 */
final class ContextRegistry {
    private ContextRegistry() {}

    private static final Object LEASE_LOCK = new Object();
    private static final Map<ZitiContext, Integer> LEASES = new HashMap<>();
    private static final Set<ZitiContext> RETIRED = Collections.newSetFromMap(new WeakHashMap<>());
    /** Leases the hosted listener holds, released when it stops. */
    private static final List<ZitiContext> LISTENER_LEASES = new CopyOnWriteArrayList<>();

    private static final Executor CONTEXT_REMOVER = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "ziti-context-remover");
        t.setDaemon(true);
        return t;
    });

    /** The context {@code current} answers, held until {@link #release}; a retired answer is replaced by a new one. */
    static ZitiContext lease(Supplier<ZitiContext> current) {
        while (true) {
            ZitiContext ctx = current.get();
            synchronized (LEASE_LOCK) {
                // Retired between the lookup and here: take the replacement.
                if (RETIRED.contains(ctx)) continue;
                LEASES.merge(ctx, 1, Integer::sum);
                return ctx;
            }
        }
    }

    /** As {@link #lease}, for the hosted listener: {@link #releaseListener} lets go of it. */
    static ZitiContext leaseForListener(Supplier<ZitiContext> current) {
        ZitiContext ctx = lease(current);
        LISTENER_LEASES.add(ctx);
        return ctx;
    }

    /** Lets go of every lease the hosted listener holds. */
    static void releaseListener() {
        for (ZitiContext ctx : LISTENER_LEASES) {
            LISTENER_LEASES.remove(ctx);
            release(ctx);
        }
    }

    /** Lets go of a lease; a retired context is removed after its last one. */
    static void release(ZitiContext ctx) {
        if (ctx == null) return;
        synchronized (LEASE_LOCK) {
            Integer n = LEASES.get(ctx);
            if (n == null) return;
            if (n > 1) {
                LEASES.put(ctx, n - 1);
                return;
            }
            LEASES.remove(ctx);
            if (!RETIRED.contains(ctx)) return;
        }
        ZitiMc.LOG.info("Removing a retired zrok context: its last user is gone");
        remove(ctx);
    }

    /**
     * Retires {@code ctx}: no new lease takes it. It is removed at once when nothing uses it, else by its last
     * {@link #release}.
     */
    static void retire(ZitiContext ctx) {
        boolean inUse;
        synchronized (LEASE_LOCK) {
            RETIRED.add(ctx);
            inUse = LEASES.containsKey(ctx);
        }
        if (inUse) {
            ZitiMc.LOG.info("Keeping the previous zrok context until its listener or connections close");
        } else {
            remove(ctx);
        }
    }

    /**
     * Removes a context from the SDK on a thread of its own, holding the lock that context creation holds: the SDK
     * adds and removes contexts on one list without locking, so a removal racing a reload's new context could drop
     * the new one from it. Never on the Netty thread that closed the last connection.
     */
    static void remove(ZitiContext ctx) {
        CONTEXT_REMOVER.execute(() -> removeNow(ctx));
    }

    /**
     * The SDK's removal only drops the context from its list: the context keeps its controller retry loop and its
     * identity until it is destroyed, so a context refused for not being Active would go on logging "failed to
     * connect to controller" for the rest of the game.
     */
    static void removeNow(ZitiContext ctx) {
        synchronized (FileIdentityProvider.SDK_LOCK) {
            Ziti.removeContext(ctx);
        }
        try {
            ctx.destroy();
        } catch (RuntimeException e) {
            ZitiMc.LOG.debug("Destroying a removed context failed: {}", e.toString());
        }
    }
}
