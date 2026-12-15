package org.openziti.minecraft.shots;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.client.gui.screens.EditServerScreen;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.ShareToLanScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.ServerList;
import net.minecraft.client.multiplayer.ServerStatusPinger;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import org.openziti.minecraft.ZitiMc;
import org.openziti.minecraft.config.ZitiMcConfig;
import org.openziti.minecraft.net.Network;
import org.openziti.minecraft.net.NetworkHolder;

import java.io.DataInputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.function.BooleanSupplier;

/**
 * Dev-only: opens the Network screens in each mode and saves screenshots, then (with
 * -Dopenziti.shots.join=<share token>) joins a zrok share. Runs only with -Dopenziti.shots=1.
 */
public final class Shots implements ClientModInitializer {

    private record Step(String name, BooleanSupplier ready, Runnable action, int after) {}

    private final Deque<Step> steps = new ArrayDeque<>();
    private int wait;
    private boolean busy;

    @Override
    public void onInitializeClient() {
        if (System.getProperty("openziti.shots") == null) return;
        Minecraft mc = Minecraft.getInstance();
        String join = System.getProperty("openziti.shots.join");
        if ("prod".equals(System.getProperty("openziti.shots"))) {
            prod(mc);
            register();
            return;
        }

        step("title", () -> mc.screen instanceof TitleScreen, () -> {
            mc.options.guiScale().set(2);
            mc.resizeDisplay();
            try {
                Path id = Path.of("config", "openziti", "identity.json");
                Files.createDirectories(id.getParent());
                if (!Files.exists(id)) Files.writeString(id, "{}");
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        }, 40);

        edit(mc, "join-internet", Network.INTERNET, "mc.example.com");
        edit(mc, "join-openziti", Network.OPENZITI, "openziti-mc");
        edit(mc, "join-zrok-first", Network.ZROK, "ozmc-my-world");
        step("real zrok root", () -> true, () -> {
            ZitiMc.config().zrok2Root = "";
            ZitiMc.saveConfig();
        }, 1);
        edit(mc, "join-zrok", Network.ZROK, "ozmc-my-world");

        world(mc);
        host(mc, "lan", Network.INTERNET, false);
        host(mc, "openziti", Network.OPENZITI, false);
        host(mc, "zrok", Network.ZROK, false);
        host(mc, "zrok-anyone", Network.ZROK, true);

        if (join != null) {
            step("leave world", () -> true, () -> leave(mc), 40);
            step("list", () -> mc.screen instanceof TitleScreen, () -> {
                ServerList list = new ServerList(mc);
                list.load();
                while (list.size() > 0) list.remove(list.get(0));
                ServerData d = new ServerData("Live zrok", join, ServerData.Type.OTHER);
                ((NetworkHolder) d).openziti$setNetwork(Network.ZROK);
                list.add(d, false);
                list.save();
                mc.setScreen(new JoinMultiplayerScreen(new TitleScreen()));
            }, 100);
            shot(mc, "list-before");
            step("join", () -> true, () -> {
                ServerList list = new ServerList(mc);
                list.load();
                ServerData d = list.get(0);
                ConnectScreen.startConnecting(new JoinMultiplayerScreen(new TitleScreen()), mc,
                    ServerAddress.parseString(d.ip), d, false, null);
            }, 400);
            shot(mc, "join-live");
            step("leave server", () -> true, () -> leave(mc), 40);
            step("list again", () -> true, () -> mc.setScreen(new JoinMultiplayerScreen(new TitleScreen())), 200);
            shot(mc, "list-after");
        }
        step("stop", () -> true, mc::stop, 1);
        register();
    }

    /**
     * Production check (-Dopenziti.shots=prod, run by runProdShots on the release jar): a
     * singleplayer world loads, and Open to LAN started from our screen answers a status ping.
     */
    private void prod(Minecraft mc) {
        Thread watchdog = new Thread(() -> {
            try {
                Thread.sleep(240_000);
            } catch (InterruptedException e) {
                return;
            }
            Step next = steps.peek();
            ZitiMc.LOG.error("[shots] RESULT timeout waiting on step {}", next == null ? "(none)" : next.name());
            Runtime.getRuntime().halt(3);
        }, "shots-watchdog");
        watchdog.setDaemon(true);
        watchdog.start();
        step("title", () -> mc.screen instanceof TitleScreen, () -> {}, 20);
        world(mc);
        step("open lan", () -> true, () -> {
            ZitiMc.config().lanNetwork = Network.INTERNET.id;
            mc.setScreen(new ShareToLanScreen(new PauseScreen(true)));
        }, 20);
        step("start lan", () -> true, () -> pressStart(mc), 40);
        step("check lan", () -> true, () -> {
            IntegratedServer server = mc.getSingleplayerServer();
            boolean published = server != null && server.isPublished();
            int port = published ? server.getPort() : -1;
            String ping = published ? legacyPing(port) : "not published";
            ZitiMc.LOG.info("[shots] RESULT singleplayer=ok lanPublished={} port={} ping={}", published, port, ping);
        }, 1);
        shot(mc, "prod-lan");
        step("leave world", () -> true, () -> leave(mc), 40);

        // Host over zrok, then status-ping the share through zrok from this same game.
        step("title again", () -> mc.screen instanceof TitleScreen, () -> {}, 20);
        world(mc);
        step("open zrok", () -> true, () -> {
            ZitiMcConfig cfg = ZitiMc.config();
            cfg.lanNetwork = Network.ZROK.id;
            cfg.zrok2ShareName = "prodcheck";
            cfg.zrok2ShareOpen = false;
            cfg.zrok2AccessGrants = new java.util.ArrayList<>();
            mc.setScreen(new ShareToLanScreen(new PauseScreen(true)));
        }, 20);
        step("start zrok", () -> true, () -> pressStart(mc), 1);
        long[] started = new long[1];
        step("zrok hosted", () -> {
            if (started[0] == 0) started[0] = System.currentTimeMillis();
            return ZitiMc.zrok2HostedShare() != null || System.currentTimeMillis() - started[0] > 60_000;
        }, () -> ZitiMc.LOG.info("[shots] RESULT zrokHosted={} error={}", ZitiMc.zrok2HostedShare(),
            ZitiMc.zrok2Error()), 40);
        ServerStatusPinger pinger = new ServerStatusPinger();
        String[] pinged = new String[1];
        step("ping zrok", () -> ZitiMc.zrok2HostedShare() != null, () -> {
            ServerData d = new ServerData("self", ZitiMc.zrok2HostedShare(), ServerData.Type.OTHER);
            ((NetworkHolder) d).openziti$setNetwork(Network.ZROK);
            Thread t = new Thread(() -> {
                long t0 = System.currentTimeMillis();
                for (int attempt = 1; attempt <= 6 && pinged[0] == null; attempt++) {
                    try {
                        pinger.pingServer(d, () -> {}, () -> pinged[0] = "ok motd=" + d.motd.getString()
                            + " after " + (System.currentTimeMillis() - t0) + "ms");
                        Thread.sleep(10_000);
                    } catch (Exception e) {
                        ZitiMc.LOG.info("[shots] zrok ping attempt {} failed: {}", attempt, e.toString());
                        try {
                            Thread.sleep(10_000);
                        } catch (InterruptedException ie) {
                            return;
                        }
                    }
                }
                if (pinged[0] == null) pinged[0] = "failed after 6 attempts";
            }, "shots-ping");
            t.setDaemon(true);
            t.start();
        }, 1);
        long[] pingStart = new long[1];
        step("zrok ping result", () -> {
            pinger.tick();
            if (pingStart[0] == 0) pingStart[0] = System.currentTimeMillis();
            return pinged[0] != null || System.currentTimeMillis() - pingStart[0] > 75_000;
        }, () -> ZitiMc.LOG.info("[shots] RESULT zrokPing={}", pinged[0] == null ? "timeout" : pinged[0]), 1);
        shot(mc, "prod-zrok");
        step("leave zrok world", () -> true, () -> leave(mc), 40);

        String join = System.getProperty("openziti.shots.join");
        if (join != null) {
            step("join " + join, () -> mc.screen instanceof TitleScreen, () -> {
                ServerData d = new ServerData("Live zrok", join, ServerData.Type.OTHER);
                ((NetworkHolder) d).openziti$setNetwork(Network.ZROK);
                ConnectScreen.startConnecting(new JoinMultiplayerScreen(new TitleScreen()), mc,
                    ServerAddress.parseString(d.ip), d, false, null);
            }, 1);
            long[] joinStart = new long[1];
            step("joined", () -> {
                if (joinStart[0] == 0) joinStart[0] = System.currentTimeMillis();
                return mc.player != null || System.currentTimeMillis() - joinStart[0] > 45_000;
            }, () -> ZitiMc.LOG.info("[shots] RESULT zrokJoin={} screen={}", mc.player != null ? "ok" : "failed",
                mc.screen == null ? "none" : mc.screen.getClass().getSimpleName()), 60);
            shot(mc, "prod-join");
            step("leave server", () -> true, () -> leave(mc), 40);
        }
        step("stop", () -> mc.screen instanceof TitleScreen, mc::stop, 1);
    }

    private static void pressStart(Minecraft mc) {
        mc.screen.children().stream()
            // the visible one: the mod keeps vanilla's Start hidden and presses it itself
            .filter(c -> c instanceof Button b && b.visible && b.getMessage().getString().startsWith("Start"))
            .map(c -> (Button) c).findFirst().orElseThrow().onPress();
    }

    /** Pre-1.7 status ping: any server answers 0xFE 0x01 with a 0xFF kick packet carrying its MOTD. */
    private static String legacyPing(int port) {
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress("127.0.0.1", port), 3000);
            s.setSoTimeout(5000);
            s.getOutputStream().write(new byte[] {(byte) 0xFE, 0x01});
            DataInputStream in = new DataInputStream(s.getInputStream());
            int id = in.read();
            if (id != 0xFF) return "bad reply " + id;
            int len = in.readUnsignedShort();
            char[] chars = new char[len];
            for (int i = 0; i < len; i++) chars[i] = in.readChar();
            return "ok " + new String(chars).replace('\0', '|');
        } catch (Exception e) {
            return "failed " + e;
        }
    }

    private void world(Minecraft mc) {
        step("world", () -> true, () -> {
            WorldDataConfiguration data = WorldDataConfiguration.DEFAULT;
            String name = "shots-" + System.currentTimeMillis();
            mc.createWorldOpenFlows().createFreshLevel(name,
                new LevelSettings(name, GameType.SURVIVAL, false, Difficulty.NORMAL, false,
                    new GameRules(data.enabledFeatures()), data),
                new WorldOptions(1234L, false, false), WorldPresets::createFlatWorldDimensions, new TitleScreen());
        }, 1);
        step("in world", () -> mc.level != null && mc.player != null, () -> {}, 60);
    }

    private void register() {
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            // disconnect() runs ticks of its own while the server stops; do not start the next step inside it
            if (busy) return;
            if (wait > 0) {
                wait--;
                return;
            }
            Step s = steps.peek();
            if (s == null || !s.ready().getAsBoolean()) return;
            steps.poll();
            ZitiMc.LOG.info("[shots] {}", s.name());
            busy = true;
            try {
                s.action().run();
            } finally {
                busy = false;
            }
            wait = s.after();
        });
    }

    // as the pause screen does: closing the level's connection is what stops the integrated server
    private static void leave(Minecraft mc) {
        if (mc.level != null) mc.level.disconnect();
        mc.disconnect(new TitleScreen());
    }

    private void step(String name, BooleanSupplier ready, Runnable action, int after) {
        steps.add(new Step(name, ready, action, after));
    }

    private void shot(Minecraft mc, String name) {
        step("shot " + name, () -> true, () -> Screenshot.grab(mc.gameDirectory, "shots-" + name + ".png",
            mc.getMainRenderTarget(), m -> ZitiMc.LOG.info("[shots] {}", m.getString())), 5);
    }

    private void edit(Minecraft mc, String name, Network network, String ip) {
        step("open " + name, () -> true, () -> {
            ServerData d = new ServerData("Alex's World", ip, ServerData.Type.OTHER);
            ((NetworkHolder) d).openziti$setNetwork(network);
            mc.setScreen(new EditServerScreen(new JoinMultiplayerScreen(new TitleScreen()), b -> {}, d));
        }, 20);
        shot(mc, name);
    }

    private void host(Minecraft mc, String name, Network network, boolean open) {
        step("open " + name, () -> true, () -> {
            ZitiMcConfig cfg = ZitiMc.config();
            cfg.lanNetwork = network.id;
            cfg.serviceName = "openziti-mc";
            cfg.zrok2ShareName = "my-world";
            cfg.zrok2ShareOpen = open;
            cfg.zrok2AccessGrants = new java.util.ArrayList<>(List.of("alex@example.com", "sam@example.com"));
            mc.setScreen(new ShareToLanScreen(new PauseScreen(true)));
        }, 20);
        shot(mc, name);
    }
}
