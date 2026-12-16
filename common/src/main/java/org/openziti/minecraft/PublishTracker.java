package org.openziti.minecraft;

import java.util.concurrent.TimeUnit;

/**
 * The bookkeeping around vanilla's {@code IntegratedServer.publishServer}: which Ziti listener attempt is current,
 * which publish calls are running, and when a listener's late result may act. See {@code ServerConnectionListenerMixin}
 * and the publish mixins, which call it.
 */
public final class PublishTracker {

    private static final org.slf4j.Logger LOG = ModLog.LOG;

    private PublishTracker() {}

    /** Counts Ziti listener starts and stops, so a late router answer only acts for its own listener. */
    private static final java.util.concurrent.atomic.AtomicLong LISTENER_ATTEMPTS = new java.util.concurrent.atomic.AtomicLong();

    /** A Ziti listener is starting: answers its attempt number. Any earlier attempt's late result is dropped. */
    public static long listenerStarting() {
        ZitiMc.setHostedHowToJoin(null);
        return LISTENER_ATTEMPTS.incrementAndGet();
    }

    /** Guards the publish bookkeeping below; a listener's late result waits on it. */
    private static final Object PUBLISH_LOCK = new Object();

    /** One publishServer call on one thread, and the overlay listener bound inside it, if any. */
    private static final class PublishCall {
        final net.minecraft.server.MinecraftServer server;
        long attempt;
        Runnable close;

        PublishCall(net.minecraft.server.MinecraftServer server) {
            this.server = server;
        }
    }

    /**
     * The publishServer call running now, or null: one publish at a time, its rollback included. Up to 26.1 vanilla
     * checks nothing itself, so Open to LAN and {@code /publish} could both get in, and the second bind would replace
     * the first listener while one call's rollback cleared the other's port and pinger.
     */
    private static PublishCall publishBusy;

    /**
     * The publishServer call running on this thread. Open to LAN publishes on the client thread and {@code /publish}
     * on the server thread, and both can run at once: each call answers only for the listener it bound itself.
     */
    private static final ThreadLocal<PublishCall> PUBLISH_CALL = new ThreadLocal<>();
    /** Attempts whose publishServer call has returned, and whether it published; only recent attempts are kept. */
    private static final java.util.NavigableMap<Long, Boolean> PUBLISH_RETURNED = new java.util.TreeMap<>();

    /**
     * IntegratedServer.publishServer starts on this thread; answers false when it must answer false at once, without
     * running: another publish is still running, or the world is already published (what vanilla's callers check
     * first, and 26.2 checks itself). A call on this thread that threw instead of returning left its record behind:
     * it is finished now, as a refused publish.
     */
    public static boolean publishStarting(net.minecraft.server.MinecraftServer server) {
        PublishCall left = PUBLISH_CALL.get();
        PUBLISH_CALL.remove();
        if (left != null) {
            synchronized (PUBLISH_LOCK) {
                if (publishBusy == left) publishBusy = null;
            }
            if (left.attempt != 0) publishFinished(left, false, left.server);
        }
        PublishCall call = new PublishCall(server);
        synchronized (PUBLISH_LOCK) {
            // A record left by another world's server is stale.
            if (publishBusy != null && publishBusy.server == server) {
                LOG.warn("Refusing a publish while another one is still running");
                return false;
            }
            if (server.isPublished()) {
                LOG.info("Refusing a publish: the world is already published");
                return false;
            }
            publishBusy = call;
        }
        PUBLISH_CALL.set(call);
        return true;
    }

    /**
     * An overlay listener for {@code attempt} is bound inside the publishServer call on this thread; {@code close}
     * closes it if vanilla then refuses the publish.
     */
    public static void publishBound(long attempt, Runnable close) {
        PublishCall call = PUBLISH_CALL.get();
        if (call == null) {
            // Not inside publishServer: there is no publish to wait for.
            LOG.warn("A Ziti listener was bound outside a publish; treating it as published");
            PublishCall now = new PublishCall(null);
            now.attempt = attempt;
            publishFinished(now, true, null);
            return;
        }
        call.attempt = attempt;
        call.close = close;
    }

    /**
     * IntegratedServer.publishServer answered {@code ok} on this thread (the client thread for Open to LAN, the server
     * thread for {@code /publish}). A listener this call bound that vanilla then refused (its LAN pinger failed after
     * the bind) is closed and vanilla's half-made publish undone: the world is not published, so nobody may reach it
     * and the player may retry. A call that bound nothing, such as a {@code /publish} refused because the world is
     * already open, touches no listener.
     */
    public static void publishReturned(net.minecraft.server.MinecraftServer server, boolean ok) {
        PublishCall call = PUBLISH_CALL.get();
        PUBLISH_CALL.remove();
        if (call == null) return;
        try {
            // Before the next publish may start: the rollback is part of this one.
            if (call.attempt != 0) publishFinished(call, ok, server);
        } finally {
            synchronized (PUBLISH_LOCK) {
                if (publishBusy == call) publishBusy = null;
            }
        }
    }

    private static void publishFinished(PublishCall call, boolean ok, net.minecraft.server.MinecraftServer server) {
        long attempt = call.attempt;
        synchronized (PUBLISH_LOCK) {
            PUBLISH_RETURNED.put(attempt, ok);
            PUBLISH_RETURNED.headMap(attempt - 64).clear();
            PUBLISH_LOCK.notifyAll();
        }
        if (ok) return;
        LOG.warn("Minecraft did not finish publishing the world; closing its {} listener",
            ZitiMc.hostingLabel());
        if (call.close != null) call.close.run();
        if (isCurrentListener(attempt)) ZitiMc.listenerStopped();
        if (server == null) return;
        try {
            if (ClientBridge.publishFailed(server)) LOG.info("Reset the failed publish so the world can be opened again");
        } catch (Exception | LinkageError t) {
            LOG.warn("Could not reset the failed publish: {}", t.toString());
        }
    }

    /**
     * Runs a listener's late result on the client thread once the publishServer call that bound it has returned, and
     * only while {@code attempt} is the current listener and vanilla published; otherwise runs {@code stale}. Waits
     * on the calling thread: a slow publish (zrok REST calls, a router) only delays the result, and a stop or newer
     * start ends the wait. If no path reports within {@link #AFTER_PUBLISH_TIMEOUT_NANOS} the wait gives up, logs it,
     * and runs {@code stale}. No lock is held while the task runs.
     */
    public static void afterPublish(long attempt, Runnable task, Runnable stale) {
        afterPublish(attempt, task, stale, AFTER_PUBLISH_TIMEOUT_NANOS);
    }

    /** How long a listener's late result waits for its publishServer call to return. Well past a zrok REST round. */
    private static final long AFTER_PUBLISH_TIMEOUT_NANOS = Timeouts.AFTER_PUBLISH.toNanos();

    static void afterPublish(long attempt, Runnable task, Runnable stale, long timeoutNanos) {
        boolean refused;
        long deadline = System.nanoTime() + timeoutNanos;
        synchronized (PUBLISH_LOCK) {
            while (!PUBLISH_RETURNED.containsKey(attempt) && isCurrentListener(attempt)) {
                long left = deadline - System.nanoTime();
                if (left <= 0) {
                    LOG.warn("The publish for listener attempt {} did not report within {}s; giving up on it", attempt,
                        TimeUnit.NANOSECONDS.toSeconds(timeoutNanos));
                    break;
                }
                try {
                    PUBLISH_LOCK.wait(Math.min(100, Math.max(1, TimeUnit.NANOSECONDS.toMillis(left))));
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
            refused = !Boolean.TRUE.equals(PUBLISH_RETURNED.get(attempt));
        }
        ClientBridge.onClientThread(() -> {
            if (!refused && isCurrentListener(attempt)) task.run();
            else stale.run();
        });
    }

    /** Whether {@code attempt} is still the listener running: no stop or newer start since. */
    public static boolean isCurrentListener(long attempt) {
        return LISTENER_ATTEMPTS.get() == attempt;
    }

    /** Ends the current listener attempt: its late result will find it stale. */
    static void listenerEnded() {
        LISTENER_ATTEMPTS.incrementAndGet();
    }
}
