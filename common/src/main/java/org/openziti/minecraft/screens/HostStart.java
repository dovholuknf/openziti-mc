package org.openziti.minecraft.screens;

import org.openziti.minecraft.ClientBridge;
import org.openziti.minecraft.SupersededException;
import org.openziti.minecraft.ShareHost;
import org.openziti.minecraft.ZitiMc;
import org.openziti.minecraft.net.Network;

import java.io.IOException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;

/**
 * The slow part of one host start on zrok or OpenZiti, shared by every screen that starts one (Open to LAN up to
 * 1.21.11, Host World on 26.x): reserve or check the share and load the context off the render thread, then, on the
 * client thread, save what the start asked for and hand the prepared service to the one listener the screen publishes.
 * Only the latest start gets that far: a later start, or leaving the screen ({@link #abandon}), drops this one.
 */
public final class HostStart {

    /** What a screen does with the outcome; every method runs on the client thread. */
    public interface Screen {
        /** False once the player has left the screen: the world must not open. */
        boolean stillShown();

        /** Prepared and committed: publish the world now (the listener is already told which service). */
        void prepared();

        /** Preparing failed and was reported to the player. */
        void failed();

        /** Runs first, whatever the outcome: the screen is no longer preparing. */
        default void finished() {}
    }

    private final ShareHost.HostRequest request;

    private HostStart(ShareHost.HostRequest request) {
        this.request = request;
    }

    /** Takes the settings as saved by this Start and prepares off-thread. {@code client} runs tasks on the render thread. */
    public static HostStart begin(Network n, Executor client, Screen screen) {
        HostStart start = new HostStart(ZitiMc.hostRequest());
        ShareHost.HostRequest request = start.request;
        CompletableFuture.supplyAsync(() -> {
            try {
                return ZitiMc.prepareHost(n, request);
            } catch (IOException e) {
                throw new CompletionException(e);
            }
        }).whenComplete((service, t) -> client.execute(() -> {
            screen.finished();
            if (t != null) {
                Throwable why = ZitiMc.hostFailureCause(t);
                if (why instanceof SupersededException) {
                    // A later start or a closed screen replaced this one: nothing to show.
                    ZitiMc.LOG.info("Host start on {} dropped: {}", n.hostLabel, why.getMessage());
                    return;
                }
                ZitiMc.LOG.error("Preparing to host on {} failed", n.hostLabel, why);
                ClientBridge.reportHostError(n.hostLabel + " hosting failed: " + why.getMessage());
                screen.failed();
                return;
            }
            // The player left the screen while it was preparing: do not open the world. The service goes only to
            // this start, so it never reaches a later /publish or another screen's start.
            if (!screen.stillShown()) return;
            // Saved here, on the client thread, only if no later start saved its settings since.
            if (n == Network.ZROK && !ZitiMc.commitHost(request, service)) return;
            ZitiMc.setLanHost(n, service);
            screen.prepared();
        }));
        return start;
    }

    /** The player left the screen while this start was preparing: it must not reach zrok2 or save anything. */
    public void abandon() {
        ZitiMc.abandon(request);
    }
}
