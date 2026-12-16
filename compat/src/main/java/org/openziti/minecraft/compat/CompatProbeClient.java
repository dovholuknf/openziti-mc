package org.openziti.minecraft.compat;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.entrypoint.EntrypointContainer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.client.multiplayer.resolver.ResolvedServerAddress;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.client.multiplayer.resolver.ServerNameResolver;

import java.lang.reflect.Method;
import java.util.Optional;

/**
 * Client side: wait for the title screen, run the checks, open each of the mod's screens and let it render, resolve a
 * Ziti service name through the mod's resolver mixin, show Add Server on each network, start a world and show Open to
 * LAN on each network, then write the result and close the game. A crash while
 * rendering ends the process without a RESULT line, which the runner script reports as a failure.
 */
public final class CompatProbeClient implements ClientModInitializer {
    private static final int SCREEN_TICKS = 40;
    private static final int TITLE_TIMEOUT_TICKS = 20 * 60 * 3;
    private static final int WORLD_TIMEOUT_TICKS = 20 * 60 * 3;
    private static final int JOIN_PHASE = 20;
    private static final int JOIN_TIMEOUT_TICKS = 20 * 120;
    private static final int LAN_HOST_PHASE = 30;
    private static final int NEG_PHASE = 40;
    private long negTime;

    private int ticks;
    private int joinAttempts;
    private int retryAt;
    private long hostStarted;
    /** What a plain TCP connect to the LAN port met right after publish; null when it was refused. */
    private String tcpWhileStarting;
    private int phaseTicks;
    private int phase;
    private Screen opened;
    private int networkIndex;

    @Override
    public void onInitializeClient() {
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
    }

    /**
     * Backstop for HiddenWindowMixin: if the window shows anyway, park it off-screen where it still renders. The handle
     * is the render thread's current GLFW context, the game window. Not a long getter on Window: other mods (Sodium)
     * add those, and one of them passed as a handle crashed glfw natively.
     */
    private static void hideWindow() {
        try {
            Class<?> glfw = Class.forName("org.lwjgl.glfw.GLFW");
            long handle = (long) glfw.getMethod("glfwGetCurrentContext").invoke(null);
            if (handle == 0L) return;
            glfw.getMethod("glfwSetWindowPos", long.class, int.class, int.class).invoke(null, handle, -20000, -20000);
        } catch (Exception | LinkageError t) {
            CompatChecks.LOG.warn("compat probe: could not move the window off-screen: {}", t.toString());
        }
    }

    private void tick(Minecraft mc) {
        ticks++;
        phaseTicks++;
        if (ticks == 1) hideWindow();
        try {
            step(mc);
        } catch (Exception | LinkageError t) {
            CompatChecks.record("client-phase-" + phase, false, CompatChecks.rootCause(t));
            finish(mc);
        }
    }

    private void step(Minecraft mc) throws Exception {
        switch (phase) {
            case 0 -> {
                if (!Screens.loading(mc) && Screens.current(mc) instanceof TitleScreen) {
                    CompatChecks.record("title-screen", true, "after " + ticks + " ticks");
                    CompatChecks.runStaticChecks();
                    if (NegativeProbe.client()) {
                        NegativeClient.serversDat(mc);
                        opened = new JoinMultiplayerScreen(new TitleScreen());
                        Screens.open(mc, opened);
                        phase = NEG_PHASE;
                        phaseTicks = 0;
                        return;
                    }
                    if (LiveJoinProbe.addServer() != null || LiveJoinProbe.savedName() != null) {
                        // Upgrade test: only the server list and a join, so any mod version (0.4.x too) can run it.
                        if (LiveJoinProbe.addServer() != null) LiveJoinProbe.addSavedServer(mc, LiveJoinProbe.addServer());
                        if (LiveJoinProbe.savedName() == null) {
                            finish(mc);
                            return;
                        }
                        phase = JOIN_PHASE;
                        phaseTicks = 0;
                        return;
                    }
                    next();
                } else if (ticks > TITLE_TIMEOUT_TICKS) {
                    CompatChecks.record("title-screen", false,
                        "stuck on " + (Screens.current(mc) == null ? "no screen" : Screens.current(mc).getClass().getName()));
                    finish(mc);
                }
            }
            case 1 -> {
                opened = configScreen(Screens.current(mc));
                Screens.open(mc, opened);
                next();
            }
            case 2 -> {
                if (phaseTicks < SCREEN_TICKS) return;
                boolean ok = Screens.current(mc) == opened;
                CompatChecks.record("config-screen", ok, ok ? opened.getClass().getName() + " rendered "
                    + SCREEN_TICKS + " ticks" : "replaced by " + Screens.current(mc));
                checkResolver();
                opened = new JoinMultiplayerScreen(new TitleScreen());
                Screens.open(mc, opened);
                next();
            }
            case 3 -> {
                if (phaseTicks < SCREEN_TICKS) return;
                boolean ok = Screens.current(mc) == opened;
                CompatChecks.record("multiplayer-screen", ok, ok ? "rendered " + SCREEN_TICKS + " ticks"
                    : "replaced by " + Screens.current(mc));
                opened = NetworkScreensProbe.addServerScreen(new JoinMultiplayerScreen(new TitleScreen()));
                Screens.open(mc, opened);
                networkIndex = 0;
                next();
            }
            // Add Server: each network in turn, rendered SCREEN_TICKS each.
            case 4 -> {
                if (!networkStep(mc, "add-server-screen", "zitimc$sync", NetworkScreensProbe.networks())) return;
                if (LiveJoinProbe.share() != null) {
                    // Live join instead of the world and Open to LAN.
                    phase = JOIN_PHASE;
                    phaseTicks = 0;
                    return;
                }
                try {
                    NetworkScreensProbe.createWorld(mc, "compat-probe-" + System.currentTimeMillis());
                    next();
                } catch (Exception | LinkageError t) {
                    CompatChecks.skip("lan-screen", "could not start a world here: " + CompatChecks.rootCause(t));
                    finish(mc);
                }
            }
            // Wait for the world, then Open to LAN.
            case 5 -> {
                if (mc.getSingleplayerServer() != null && mc.level != null && mc.player != null) {
                    opened = LanScreens.open(mc);
                    Screens.open(mc, opened);
                    networkIndex = 0;
                    next();
                } else if (phaseTicks > WORLD_TIMEOUT_TICKS) {
                    CompatChecks.skip("lan-screen", "world did not load in " + WORLD_TIMEOUT_TICKS / 20 + "s");
                    finish(mc);
                }
            }
            case 6 -> {
                if (!networkStep(mc, "lan-screen", "zitimc$layout", LanScreens.networks())) return;
                if (LiveJoinProbe.lanHostName() == null) {
                    finish(mc);
                    return;
                }
                phase = LAN_HOST_PHASE;
                phaseTicks = 0;
            }
            // Open to LAN on zrok, then keep the world up until the runner's other client has joined.
            case LAN_HOST_PHASE -> {
                LanScreens.host(mc, opened, LiveJoinProbe.lanHostName());
                hostStarted = System.currentTimeMillis();
                // Right after publish, while the share is still being reserved and bound: the window in which a
                // vanilla TCP listener would be open if the overlay bind came after it.
                tcpWhileStarting = LiveJoinProbe.tcpAnswer(LiveJoinProbe.lanPort(mc));
                next();
            }
            case LAN_HOST_PHASE + 1 -> {
                String share = Serving.hostedShare();
                if (share != null) {
                    CompatChecks.record("lan-host", true, "hosting " + share + " after "
                        + (System.currentTimeMillis() - hostStarted) / 1000 + "s");
                    String tcpHosting = LiveJoinProbe.tcpAnswer(LiveJoinProbe.lanPort(mc));
                    // The bind itself, seen in the server: catches a TCP listener opened and closed again inside
                    // publishServer, which the connects below can miss. Then the connects, from outside.
                    String tcp = Listeners.tcp() != null ? "server bound a TCP listener: " + Listeners.tcp()
                        : Listeners.seen() == 0 ? "the probe saw no listener added, so cannot tell whether TCP was bound"
                        : tcpWhileStarting != null ? "while starting: " + tcpWhileStarting
                        : tcpHosting != null ? "while hosting: " + tcpHosting : null;
                    CompatChecks.record("lan-no-tcp", tcp == null, tcp != null ? tcp
                        : Listeners.seen() + " listener(s) added, none bound to TCP; TCP connect to port "
                            + LiveJoinProbe.lanPort(mc) + " refused while starting and while hosting");
                    hostStarted = System.currentTimeMillis();
                    next();
                } else if (System.currentTimeMillis() - hostStarted > Serving.HOST_TIMEOUT_MS) {
                    CompatChecks.record("lan-host", false, "no share after " + Serving.HOST_TIMEOUT_MS / 1000
                        + "s: " + Serving.hostError());
                    finish(mc);
                }
            }
            case LAN_HOST_PHASE + 2 -> {
                if (Serving.stopRequested(hostStarted)) {
                    // The pause menu shows "Hosting over zrok: share ..." under its title.
                    Screens.open(mc, new PauseScreen(true));
                    next();
                }
            }
            case LAN_HOST_PHASE + 3 -> {
                if (phaseTicks == 20) LiveJoinProbe.screenshot(mc);
                if (phaseTicks >= 30) {
                    if (VoiceResults.enabled()) VoiceResults.recordMissing();
                    finish(mc);
                }
            }
            // -Pnegative=client: the multiplayer screen on the damaged servers.dat, then a world and Open to LAN.
            case NEG_PHASE -> {
                if (phaseTicks < SCREEN_TICKS) return;
                boolean ok = Screens.current(mc) == opened;
                CompatChecks.record("neg-servers-dat-screen", ok, ok ? "multiplayer screen rendered on the last servers.dat"
                    : "replaced by " + Screens.current(mc));
                NetworkScreensProbe.createWorld(mc, "compat-neg-" + System.currentTimeMillis());
                next();
            }
            case NEG_PHASE + 1 -> {
                if (mc.getSingleplayerServer() != null && mc.level != null && mc.player != null) {
                    if (phaseTicks < 100) return;
                    opened = LanScreens.open(mc);
                    Screens.open(mc, opened);
                    next();
                } else if (phaseTicks > WORLD_TIMEOUT_TICKS) {
                    CompatChecks.record("neg-lan-world", false, "world did not load in " + WORLD_TIMEOUT_TICKS / 20 + "s");
                    finish(mc);
                }
            }
            case NEG_PHASE + 2 -> {
                if (phaseTicks < 30) return;
                NegativeClient.lanCancelled(mc, opened);
                next();
            }
            case NEG_PHASE + 3 -> {
                if (phaseTicks < 20) return;
                negTime = mc.level.getGameTime();
                NegativeClient.lanTwice(mc);
                next();
            }
            case NEG_PHASE + 4 -> {
                if (phaseTicks < 60) return;
                long advanced = mc.level == null ? -1 : mc.level.getGameTime() - negTime;
                CompatChecks.record("neg-lan-world-alive", advanced > 0, "world ticks advanced " + advanced
                    + " in the 3 s after the failed Starts");
                finish(mc);
            }
            case JOIN_PHASE -> {
                Screens.open(mc, new TitleScreen());
                CompatChecks.LOG.info("compat live-join: connecting to {}", LiveJoinProbe.target());
                LiveJoinProbe.connectTarget(mc);
                joinAttempts = 1;
                retryAt = 0;
                next();
            }
            // Wait until the player is in the world, stay a moment, screenshot, then close the game.
            case JOIN_PHASE + 1 -> {
                if (mc.player != null && mc.level != null) {
                    CompatChecks.record("live-join", true, "in the world on " + LiveJoinProbe.target() + " after "
                        + phaseTicks / 20 + "s");
                    next();
                } else if (Screens.current(mc) instanceof net.minecraft.client.gui.screens.DisconnectedScreen) {
                    // A fresh zrok share answers "Nobody is hosting" for its first seconds: try again, unless the
                    // server turned this client away (version, login).
                    String why = LiveJoinProbe.describe(Screens.current(mc));
                    boolean refused = why.contains("ncompatible") || why.contains("utdated")
                        || why.contains("Invalid session") || why.contains("Failed to log in");
                    if (refused || phaseTicks > JOIN_TIMEOUT_TICKS) {
                        CompatChecks.record("live-join", false, "not in the world after " + phaseTicks / 20
                            + "s, " + joinAttempts + " attempts; " + why);
                        finish(mc);
                    } else if (retryAt == 0) {
                        CompatChecks.LOG.info("compat live-join: attempt {} failed ({}); retrying", joinAttempts, why);
                        retryAt = phaseTicks + 100;
                    } else if (phaseTicks >= retryAt) {
                        retryAt = 0;
                        joinAttempts++;
                        Screens.open(mc, new TitleScreen());
                        LiveJoinProbe.connectTarget(mc);
                    }
                } else if (phaseTicks > JOIN_TIMEOUT_TICKS) {
                    CompatChecks.record("live-join", false, "not in the world after " + phaseTicks / 20
                        + "s, " + joinAttempts + " attempts; " + LiveJoinProbe.describe(Screens.current(mc)));
                    finish(mc);
                }
            }
            case JOIN_PHASE + 2 -> {
                if (phaseTicks == 30) LiveJoinProbe.showF3(mc);
                if (phaseTicks == 70) LiveJoinProbe.screenshot(mc);
                // Then F3 off and the pause menu, which shows "Connected over zrok: share ..." under its title, once
                // vanilla's join toasts are gone (they wait while the game is paused).
                if (phaseTicks == 80) LiveJoinProbe.showF3(mc);
                if (phaseTicks == 220) Screens.open(mc, new PauseScreen(true));
                if (phaseTicks == 250) LiveJoinProbe.screenshot(mc);
                if (phaseTicks < 260) return;
                if (VoiceResults.enabled() && !VoiceResults.done() && phaseTicks < VoiceResults.WAIT_TICKS) return;
                if (VoiceResults.enabled()) VoiceResults.recordMissing();
                finish(mc);
            }
            default -> {
            }
        }
    }

    /**
     * Shows the opened screen on each network for SCREEN_TICKS. Records the check and answers true once every network
     * has rendered, or false while it is still going.
     */
    private boolean networkStep(Minecraft mc, String check, String layoutMethod, Object[] networks) throws Exception {
        if (phaseTicks == 1) {
            if (Screens.current(mc) != opened) {
                CompatChecks.record(check, false, "replaced by " + Screens.current(mc));
                networkIndex = networks.length;
                return true;
            }
            NetworkScreensProbe.selectNetwork(opened, networks[networkIndex], layoutMethod);
        }
        // A screenshot of each screen on zrok, which shows the token box and "Get a zrok account" on a fresh game.
        if (phaseTicks == SCREEN_TICKS - 5 && "ZROK".equals(String.valueOf(networks[networkIndex]))) {
            LiveJoinProbe.screenshot(mc);
        }
        if (phaseTicks < SCREEN_TICKS) return false;
        if (Screens.current(mc) != opened) {
            CompatChecks.record(check, false, networks[networkIndex] + " replaced by " + Screens.current(mc));
            return true;
        }
        networkIndex++;
        phaseTicks = 0;
        if (networkIndex < networks.length) return false;
        CompatChecks.record(check, true, opened.getClass().getName() + " rendered each network "
            + SCREEN_TICKS + " ticks");
        return true;
    }

    private void next() {
        phase++;
        phaseTicks = 0;
    }

    private void finish(Minecraft mc) {
        phase = 99;
        CompatChecks.writeResults();
        CompatChecks.haltSoon(30);
        mc.stop();
    }

    /** Builds the mod's config screen the way ModMenu does: through the mod's "modmenu" entrypoint. */
    private static Screen configScreen(Screen parent) throws Exception {
        for (EntrypointContainer<Object> c : FabricLoader.getInstance().getEntrypointContainers("modmenu", Object.class)) {
            if (!c.getProvider().getMetadata().getId().equals("openziti")) continue;
            Object api = c.getEntrypoint();
            Object factory = api.getClass().getMethod("getModConfigScreenFactory").invoke(api);
            Method create = null;
            for (Method m : factory.getClass().getMethods()) {
                if (m.getName().equals("create") && m.getParameterCount() == 1) create = m;
            }
            if (create == null) throw new IllegalStateException("config screen factory has no create(Screen)");
            create.setAccessible(true);
            return (Screen) create.invoke(factory, parent);
        }
        throw new IllegalStateException("openziti has no modmenu entrypoint");
    }

    /** A bare service name must resolve to the mod's Ziti address, which only happens if the resolver mixin ran. */
    private static void checkResolver() {
        // Since D7 a one-word name with no saved Network is not guessed as OpenZiti, so register the network the way a
        // saved entry does. Reflection: jars from before DialPlan (0.4.x) guess one-word names and need nothing.
        try {
            Class<?> network = Class.forName("org.openziti.minecraft.net.Network");
            Class.forName("org.openziti.minecraft.net.DialPlan")
                .getMethod("register", String.class, network, String.class)
                .invoke(null, "compatprobe", network.getField("OPENZITI").get(null), null);
        } catch (ReflectiveOperationException e) {
            // An older jar: it guesses the network itself.
        }
        Optional<ResolvedServerAddress> r = ServerNameResolver.DEFAULT.resolveAddress(
            ServerAddress.parseString("compatprobe"));
        String got = r.map(a -> a.asInetSocketAddress().getClass().getName()).orElse("nothing");
        CompatChecks.record("resolver-mixin", got.endsWith(".ZitiSocketAddress"), "resolved to " + got);
    }
}
