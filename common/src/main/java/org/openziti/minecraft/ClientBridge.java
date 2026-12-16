package org.openziti.minecraft;

/**
 * What the mod needs from the client and has no business knowing how to do: show a toast or chat line, run on the
 * client thread, undo vanilla's publish. The client registers each at start-up; a dedicated server leaves the
 * defaults, which do nothing (and run a task at once).
 */
public final class ClientBridge {

    private static final org.slf4j.Logger LOG = ModLog.LOG;

    private ClientBridge() {}

    /** Shows a hosting failure to the player; set by the client. */
    private static volatile java.util.function.Consumer<String> HOST_ERROR_SINK = m -> {};

    /** Shows a short, harmless note to the player; set by the client. */
    private static volatile java.util.function.Consumer<String> NOTICE_SINK = m -> {};

    private static volatile boolean NOTICE_SINK_SET;
    private static final java.util.List<String> NOTICES = new java.util.ArrayList<>();

    public static void setNoticeSink(java.util.function.Consumer<String> sink) {
        java.util.List<String> held;
        synchronized (NOTICES) {
            NOTICE_SINK = sink;
            NOTICE_SINK_SET = true;
            held = new java.util.ArrayList<>(NOTICES);
            NOTICES.clear();
        }
        held.forEach(ClientBridge::reportNotice);
    }

    /** Shown at once when a client screen is ready, else kept until the client sets its sink. */
    public static void reportNotice(String message) {
        synchronized (NOTICES) {
            if (!NOTICE_SINK_SET) {
                NOTICES.add(message);
                return;
            }
        }
        try {
            NOTICE_SINK.accept(message);
        } catch (Exception | LinkageError t) {
            LOG.warn("Could not show notice: {}", t.toString());
        }
    }

    public static void setHostErrorSink(java.util.function.Consumer<String> sink) {
        HOST_ERROR_SINK = sink;
    }

    /** Shows a hosting notice (not an error) to the player; set by the client. */
    private static volatile java.util.function.Consumer<String> HOST_NOTICE_SINK = m -> {};

    public static void setHostNoticeSink(java.util.function.Consumer<String> sink) {
        HOST_NOTICE_SINK = sink;
    }

    /**
     * Marks an integrated server unpublished again, answering false when it is not the player's
     * open world; set by the client. Runs on the client thread, like vanilla's own publish.
     */
    private static volatile java.util.function.Predicate<net.minecraft.server.MinecraftServer> UNPUBLISH_SINK = s -> false;

    public static void setUnpublishSink(java.util.function.Predicate<net.minecraft.server.MinecraftServer> sink) {
        UNPUBLISH_SINK = sink;
    }

    /**
     * Undoes vanilla's publish after the Ziti listener failed, so Open to LAN or /publish can run
     * again. Answers false when {@code server} is no longer the player's open world.
     */
    public static boolean unpublish(net.minecraft.server.MinecraftServer server) {
        try {
            return UNPUBLISH_SINK.test(server);
        } catch (Exception | LinkageError t) {
            LOG.warn("Could not mark the world unpublished: {}", t.toString());
            return true;
        }
    }

    /** Runs a task on the client thread; set by the client. Without a client it runs at once. */
    private static volatile java.util.function.Consumer<Runnable> CLIENT_THREAD = Runnable::run;

    public static void setClientThread(java.util.function.Consumer<Runnable> executor) {
        CLIENT_THREAD = executor;
    }

    /**
     * Queues a task on the client thread. Open to LAN binds the listener in the middle of
     * vanilla's publish on that thread, so the task runs only after vanilla has finished
     * publishing (port, LAN announcer, multiplayer scope) and can undo all of it.
     */
    public static void onClientThread(Runnable task) {
        CLIENT_THREAD.accept(task);
    }

    /**
     * Resets the publish state vanilla leaves behind when publishServer fails after its bind, answering whether it did;
     * set by the client. Up to 26.1 vanilla sets the port before its LAN pinger, so a failed pinger leaves the world
     * looking published and every retry is refused. 26.2 and later need nothing: the scope is set last.
     */
    private static volatile java.util.function.Predicate<net.minecraft.server.MinecraftServer> PUBLISH_FAILED_SINK = s -> false;

    public static void setPublishFailedSink(java.util.function.Predicate<net.minecraft.server.MinecraftServer> sink) {
        PUBLISH_FAILED_SINK = sink;
    }

    /** Tells the player their world is now open to friends, and how they join. */
    public static void reportHostReady(String message) {
        try {
            HOST_NOTICE_SINK.accept(message);
        } catch (Exception | LinkageError t) {
            LOG.warn("Could not show hosting notice: {}", t.toString());
        }
    }

    /** Tells the player why the world could not be opened to friends. */
    public static void reportHostError(String message) {
        try {
            HOST_ERROR_SINK.accept(message);
        } catch (Exception | LinkageError t) {
            LOG.warn("Could not show hosting error: {}", t.toString());
        }
    }

    /** True when the failed-publish reset reset something. */
    static boolean publishFailed(net.minecraft.server.MinecraftServer server) {
        return PUBLISH_FAILED_SINK.test(server);
    }
}
