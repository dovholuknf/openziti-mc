package org.openziti.minecraft.compat;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.loader.api.FabricLoader;

/** Server side: once the dedicated server has started, run the checks, write the result, stop the server. */
public final class CompatProbe implements ModInitializer {
    @Override
    public void onInitialize() {
        if (FabricLoader.getInstance().getEnvironmentType() != EnvType.SERVER) return;
        if (NegativeProbe.bindFail()) {
            ServerLifecycleEvents.SERVER_STARTING.register(server -> NegativeProbe.bindFailSetUp());
        }
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            if (NegativeProbe.bindFail()) {
                NegativeProbe.serverStarted();
                return;
            }
            CompatChecks.record("server-started", true, null);
            CompatChecks.runStaticChecks();
            if (NegativeProbe.enabled()) {
                // Off the server thread: the scenarios wait on dead controllers and fake APIs.
                Thread t = new Thread(() -> {
                    try {
                        NegativeProbe.run();
                    } finally {
                        CompatChecks.writeResults();
                        CompatChecks.haltSoon(30);
                        server.halt(false);
                    }
                }, "openziti-negative-main");
                t.setDaemon(true);
                t.start();
                return;
            }
            if (Serving.stopFile() != null) {
                serve(server);
                return;
            }
            CompatChecks.writeResults();
            CompatChecks.haltSoon(30);
            server.halt(false);
        });
    }

    /**
     * Serve mode (-Dopenziti.compat.serve=<stop file>): the server hosts its zrok share (serverEnabled and serverNetwork in
     * the run's config) until the runner, after a client has joined, creates the stop file.
     */
    private static void serve(net.minecraft.server.MinecraftServer server) {
        if (Boolean.getBoolean("openziti.compat.serveOpenZiti")) {
            // The runner waits for the mod's "Ziti listener bound" log line; any mod version logs it.
            Thread t = new Thread(() -> {
                CompatChecks.record("serve", true, "serving until the stop file");
                long since = System.currentTimeMillis();
                while (!Serving.stopRequested(since)) pause();
                CompatChecks.writeResults();
                CompatChecks.haltSoon(30);
                server.halt(false);
            }, "openziti-compat-serve");
            t.setDaemon(true);
            t.start();
            return;
        }
        Thread t = new Thread(() -> {
            long start = System.currentTimeMillis();
            String share = null;
            while (share == null && System.currentTimeMillis() - start < Serving.HOST_TIMEOUT_MS) {
                share = Serving.hostedShare();
                if (share == null) pause();
            }
            if (share != null) {
                CompatChecks.record("zrok-host", true, "hosting " + share);
                long since = System.currentTimeMillis();
                while (!Serving.stopRequested(since)) pause();
            } else {
                CompatChecks.record("zrok-host", false, "no share after " + Serving.HOST_TIMEOUT_MS / 1000 + "s: "
                    + Serving.hostError());
            }
            CompatChecks.writeResults();
            CompatChecks.haltSoon(30);
            server.halt(false);
        }, "openziti-compat-serve");
        t.setDaemon(true);
        t.start();
    }

    private static void pause() {
        try {
            Thread.sleep(500);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
    }
}
