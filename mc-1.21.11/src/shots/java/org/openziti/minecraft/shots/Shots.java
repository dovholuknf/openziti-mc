package org.openziti.minecraft.shots;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.ManageServerScreen;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.ShareToLanScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.ServerList;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.network.chat.Component;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import org.openziti.minecraft.ZitiMc;
import org.openziti.minecraft.compat.Toasts;
import org.openziti.minecraft.config.ZitiMcConfig;
import org.openziti.minecraft.fabric.ZitiMcModMenu;
import org.openziti.minecraft.net.Network;
import org.openziti.minecraft.net.NetworkHolder;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.function.BooleanSupplier;

/**
 * Dev-only screen tour for Minecraft 1.21.11 (runProdShots, -Dopenziti.shots=prod): opens every screen and surface the
 * mod adds, in each state that can be reached offline, and saves screenshots/shots-NAME-g2.png and -g3.png (GUI scale
 * 2 and 3). Uses only the mod API that every 0.5.x jar has, so the same harness shoots an old jar and a new one for a
 * before/after comparison. No zrok account and no OpenZiti network are used: the zrok environment points at an empty
 * folder, the OpenZiti identity has a throwaway key and no controller behind it, and bad-identity.json is "{}".
 */
public final class Shots implements ClientModInitializer {

    private record Step(String name, BooleanSupplier ready, Runnable action, int after) {}

    private final Deque<Step> steps = new ArrayDeque<>();
    private int wait;
    private boolean busy;
    private Path identity;
    /** Not an identity at all, for the error scenes. */
    private Path badIdentity;

    @Override
    public void onInitializeClient() {
        if (System.getProperty("openziti.shots") == null) return;
        Minecraft mc = Minecraft.getInstance();
        identity = Path.of("config", "openziti", "identity.json").toAbsolutePath();
        badIdentity = Path.of("config", "openziti", "bad-identity.json").toAbsolutePath();
        Thread watchdog = new Thread(() -> {
            try {
                Thread.sleep(600_000);
            } catch (InterruptedException e) {
                return;
            }
            Step next = steps.peek();
            ZitiMc.LOG.error("[shots] timeout waiting on step {}", next == null ? "(none)" : next.name());
            Runtime.getRuntime().halt(3);
        }, "shots-watchdog");
        watchdog.setDaemon(true);
        watchdog.start();

        // A new game folder opens the accessibility onboarding screen first; skip it.
        step("title", () -> mc.screen != null && (mc.screen instanceof TitleScreen
            || mc.screen.getClass().getSimpleName().contains("Onboarding")
            || mc.screen.getClass().getName().endsWith("class_8032")), () -> {
            mc.options.onboardAccessibility = false;
            // No "Move with W, A, S and D" toast over the screens.
            mc.getTutorial().setStep(net.minecraft.client.tutorial.TutorialSteps.NONE);
            mc.options.save();
            mc.setScreen(new TitleScreen());
            try {
                Files.createDirectories(identity.getParent());
                // An enrolled identity's shape with a throwaway key and no network behind it.
                Files.writeString(identity, fakeIdentity(identity.getParent()));
                Files.writeString(badIdentity, "{}");
                Path noZrok = Path.of("no-zrok-env").toAbsolutePath();
                Files.createDirectories(noZrok);
                ZitiMcConfig cfg = ZitiMc.config();
                cfg.zrok2Root = noZrok.toString();
                cfg.identityPath = identity.toString();
                reset(cfg);
                ZitiMc.saveConfig();
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        }, 40);

        // Mod Menu, with this mod selected.
        step("modmenu", () -> true, () -> mc.setScreen(modsScreen(new TitleScreen())), 10);
        step("modmenu select", () -> true, () -> selectMod(mc.screen, "openziti"), 10);
        shot(mc, "modmenu");

        // Settings screen: top, then scrolled to the end.
        step("config", () -> true, () -> mc.setScreen(configScreen(new TitleScreen())), 10);
        shot(mc, "config");
        step("config scroll", () -> true, () -> scrollToEnd(mc.screen), 10);
        // A scale change re-inits the screen, which scrolls back to the top.
        shot(mc, "config-end", () -> scrollToEnd(mc.screen));

        // The questions the settings screen asks.
        Runnable confirmName = () -> mc.setScreen(confirm("confirmNameScreen",
            new Class<?>[] {String.class, String.class}, new Object[] {"new-world", "my-world"},
            () -> new ConfirmScreen(b -> {},
                Component.translatable("text.openziti.zrok2.confirmName.title"),
                Component.translatable("text.openziti.zrok2.confirmName.message", "ozmc-new-world", "ozmc-my-world"))));
        step("confirm name", () -> true, confirmName, 10);
        shot(mc, "confirm-name", confirmName);
        Runnable confirmMode = () -> mc.setScreen(confirm("confirmModeScreen",
            new Class<?>[] {boolean.class, String.class}, new Object[] {true, "ozmc-my-world"},
            () -> new ConfirmScreen(b -> {},
                Component.translatable("text.openziti.zrok2.confirmMode.title"),
                Component.translatable("text.openziti.zrok2.confirmMode.open", "ozmc-my-world"))));
        step("confirm mode", () -> true, confirmMode, 10);
        shot(mc, "confirm-mode", confirmMode);

        // Multiplayer list with one server per network.
        step("server list", () -> true, () -> {
            ServerList list = new ServerList(mc);
            list.load();
            while (list.size() > 0) list.remove(list.get(0));
            list.add(server("Survival SMP", "mc.example.com", Network.INTERNET, null), false);
            // The ping loads the entry's identity: the bad one fails at once, as the screen shows when it does.
            list.add(server("Office world (OpenZiti)", "openziti-mc", Network.OPENZITI, badIdentity.toString()), false);
            list.add(server("Alex's World (zrok)", "ozmc-alex-world", Network.ZROK, null), false);
            list.save();
            mc.setScreen(new JoinMultiplayerScreen(new TitleScreen()));
        }, 200);
        shot(mc, "server-list");

        // Add Server on each network.
        edit(mc, "add-server", "", "", null);
        edit(mc, "edit-internet", "Survival SMP", "mc.example.com", Network.INTERNET);
        step("no identity", () -> true, () -> ZitiMc.config().identityPath = "config/openziti/missing.json", 1);
        edit(mc, "edit-openziti-empty", "Office world", "", Network.OPENZITI);
        step("identity", () -> true, () -> ZitiMc.config().identityPath = identity.toString(), 1);
        edit(mc, "edit-openziti", "Office world", "openziti-mc", Network.OPENZITI);
        step("bad identity", () -> true, () -> ZitiMc.config().identityPath = badIdentity.toString(), 1);
        edit(mc, "edit-openziti-bad", "Office world", "openziti-mc", Network.OPENZITI);
        step("identity again", () -> true, () -> ZitiMc.config().identityPath = identity.toString(), 1);
        edit(mc, "edit-zrok", "Alex's World", "ozmc-alex-world", Network.ZROK);

        // Toasts the zrok setup shows.
        step("toast ok", () -> true, () -> {
            mc.setScreen(new TitleScreen());
            toast(mc, "readyToast", "zrok is ready", "This computer can now join and host zrok worlds.", null);
        }, 30);
        shot(mc, "toast-ready");
        step("toast failed", () -> true, () -> toast(mc, "failedToast", "zrok setup failed",
            null, "zrok2 enable failed: HTTP 401 (the account token was not accepted)"), 30);
        shot(mc, "toast-failed");

        // Joining fails: no identity behind the OpenZiti server, no zrok environment for the share.
        join(mc, "join-openziti-failed", server("Office world", "openziti-mc", Network.OPENZITI, badIdentity.toString()));
        join(mc, "join-zrok-failed", server("Alex's World", "ozmc-alex-world", Network.ZROK, null));

        // A world: pause menu, then Open to LAN on each network.
        world(mc);
        step("pause", () -> true, () -> mc.setScreen(new PauseScreen(true)), 10);
        shot(mc, "pause");
        host(mc, "lan-internet", Network.INTERNET, false, List.of());
        host(mc, "lan-openziti", Network.OPENZITI, false, List.of());
        host(mc, "lan-zrok", Network.ZROK, false, List.of("alex@example.com", "sam@example.com"));
        host(mc, "lan-zrok-anyone", Network.ZROK, true, List.of());
        step("lan zrok blank", () -> true, () -> {
            ZitiMcConfig cfg = ZitiMc.config();
            cfg.lanNetwork = Network.ZROK.id;
            cfg.zrok2ShareName = "";
            mc.setScreen(new ShareToLanScreen(new PauseScreen(true)));
        }, 10);
        shot(mc, "lan-zrok-blank");

        // Hosting fails on OpenZiti with a file that is not an identity: the red chat line, at once. The
        // throwaway identity would wait out the SDK's controller timeout instead.
        step("host openziti", () -> true, () -> {
            ZitiMcConfig cfg = ZitiMc.config();
            cfg.identityPath = badIdentity.toString();
            cfg.lanNetwork = Network.OPENZITI.id;
            cfg.serviceName = "openziti-mc";
            mc.setScreen(new ShareToLanScreen(new PauseScreen(true)));
        }, 10);
        step("press start", () -> true, () -> pressStart(mc), 100);
        step("close screen", () -> true, () -> mc.setScreen(null), 20);
        shot(mc, "host-failed-chat");

        step("leave", () -> true, () -> leave(mc), 60);
        step("stop", () -> mc.screen instanceof TitleScreen, mc::stop, 1);
        register();
    }

    private static void reset(ZitiMcConfig cfg) {
        cfg.serverEnabled = false;
        cfg.serverNetwork = "";
        cfg.serviceName = "openziti-mc";
        cfg.zrok2ShareName = "my-world";
        cfg.zrok2ShareOpen = false;
        cfg.zrok2AccessGrants = new ArrayList<>(List.of("alex@example.com", "sam@example.com"));
    }

    private static ServerData server(String name, String ip, Network network, String identity) {
        ServerData d = new ServerData(name, ip, ServerData.Type.OTHER);
        if (network != null) ((NetworkHolder) d).openziti$setNetwork(network);
        if (identity != null) ((NetworkHolder) d).openziti$setIdentity(identity);
        return d;
    }

    private static Screen modsScreen(Screen parent) {
        try {
            return (Screen) Class.forName("com.terraformersmc.modmenu.gui.ModsScreen").getConstructor(Screen.class)
                .newInstance(parent);
        } catch (ReflectiveOperationException e) {
            throw new RuntimeException(e);
        }
    }

    /** Selects a mod in Mod Menu's list, as a click on it would. */
    private static void selectMod(Screen screen, String id) {
        try {
            Class<?> widget = Class.forName("com.terraformersmc.modmenu.gui.widget.ModListWidget");
            Object list = null;
            for (Field f : screen.getClass().getDeclaredFields()) {
                if (f.getType() == widget) {
                    f.setAccessible(true);
                    list = f.get(screen);
                }
            }
            if (list == null) throw new IllegalStateException("no ModListWidget");
            List<?> entries = ((net.minecraft.client.gui.components.AbstractSelectionList<?>) list).children();
            for (Object e : entries) {
                Object mod = e.getClass().getMethod("getMod").invoke(e);
                if (id.equals(mod.getClass().getMethod("getId").invoke(mod))) {
                    for (Method m : widget.getMethods()) {
                        if (m.getName().equals("select") && m.getParameterCount() == 1) {
                            m.invoke(list, e);
                            return;
                        }
                    }
                }
            }
            ZitiMc.LOG.warn("[shots] mod {} not in Mod Menu's list", id);
        } catch (ReflectiveOperationException e) {
            throw new RuntimeException(e);
        }
    }

    private static Screen configScreen(Screen parent) {
        return new ZitiMcModMenu().getModConfigScreenFactory().create(parent);
    }

    /** The mod's own toast, from NetworkScreens when this jar has it, else the text the 0.5.0 code shows. */
    /** The mod's confirm screen factory when the jar has it, else the old ConfirmScreen. */
    private static net.minecraft.client.gui.screens.Screen confirm(String method, Class<?>[] types, Object[] args,
            java.util.function.Supplier<net.minecraft.client.gui.screens.Screen> old) {
        try {
            Class<?> ns = Class.forName("org.openziti.minecraft.screens.NetworkScreens");
            Class<?>[] all = new Class<?>[types.length + 1];
            all[0] = it.unimi.dsi.fastutil.booleans.BooleanConsumer.class;
            System.arraycopy(types, 0, all, 1, types.length);
            Object[] values = new Object[args.length + 1];
            values[0] = (it.unimi.dsi.fastutil.booleans.BooleanConsumer) b -> {};
            System.arraycopy(args, 0, values, 1, args.length);
            return (net.minecraft.client.gui.screens.Screen) ns.getMethod(method, all).invoke(null, values);
        } catch (NoSuchMethodException | ClassNotFoundException ignored) {
            return old.get();
        } catch (ReflectiveOperationException e) {
            throw new RuntimeException(e);
        }
    }

    private static void toast(Minecraft mc, String method, String title, String body, String why) {
        try {
            Class<?> ns = Class.forName("org.openziti.minecraft.screens.NetworkScreens");
            Object t = why == null ? ns.getMethod(method).invoke(null) : ns.getMethod(method, String.class).invoke(null, why);
            if (t instanceof Component[] pair) {
                // an older jar returned a title and body pair
                Toasts.show(mc, pair[0], pair[1]);
            } else {
                Toasts.show(mc, (Component) t.getClass().getMethod("title").invoke(t),
                    (Component) t.getClass().getMethod("body").invoke(t));
            }
            return;
        } catch (NoSuchMethodException | ClassNotFoundException ignored) {
            // an older jar
        } catch (ReflectiveOperationException e) {
            throw new RuntimeException(e);
        }
        Toasts.show(mc, Component.literal(title), Component.literal(body != null ? body : why));
    }

    private void join(Minecraft mc, String name, ServerData d) {
        step("join " + name, () -> true, () -> {
            mc.setScreen(new TitleScreen());
            ConnectScreen.startConnecting(new JoinMultiplayerScreen(new TitleScreen()), mc,
                ServerAddress.parseString(d.ip), d, false, null);
        }, 1);
        long[] start = new long[1];
        step("failed " + name, () -> {
            if (start[0] == 0) start[0] = System.currentTimeMillis();
            return !(mc.screen instanceof ConnectScreen) || System.currentTimeMillis() - start[0] > 60_000;
        }, () -> {}, 10);
        shot(mc, name);
    }

    private static void pressStart(Minecraft mc) {
        for (GuiEventListener c : mc.screen.children()) {
            // the visible one: the mod keeps vanilla's Start hidden and presses it itself
            if (c instanceof Button b && b.visible && b.getMessage().getString().startsWith("Start")) {
                b.onPress(null);
                return;
            }
        }
        throw new IllegalStateException("no Start button");
    }

    private void world(Minecraft mc) {
        step("world", () -> true, () -> {
            WorldDataConfiguration data = WorldDataConfiguration.DEFAULT;
            String name = "shots-" + System.currentTimeMillis();
            mc.createWorldOpenFlows().createFreshLevel(name,
                new LevelSettings(name, GameType.CREATIVE, false, Difficulty.PEACEFUL, true,
                    new GameRules(data.enabledFeatures()), data),
                new WorldOptions(1234L, false, false), WorldPresets::createNormalWorldDimensions, new TitleScreen());
        }, 1);
        step("in world", () -> mc.level != null && mc.player != null, () -> {}, 100);
    }

    private void register() {
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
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
            } catch (Exception | LinkageError t) {
                ZitiMc.LOG.error("[shots] step {} failed", s.name(), t);
            } finally {
                busy = false;
            }
            wait = s.after();
        });
    }

    private static void leave(Minecraft mc) {
        if (mc.level != null) mc.level.disconnect(Component.literal("shots"));
        mc.disconnect(new TitleScreen(), false);
    }

    private void step(String name, BooleanSupplier ready, Runnable action, int after) {
        steps.add(new Step(name, ready, action, after));
    }

    /** Scrolls Cloth's entry list to its end, found by its scrollTo(double, boolean). */
    private static void scrollToEnd(net.minecraft.client.gui.screens.Screen screen) {
        for (Object child : screen.children()) {
            for (Class<?> c = child.getClass(); c != null; c = c.getSuperclass()) {
                try {
                    java.lang.reflect.Method m = c.getDeclaredMethod("scrollTo", double.class, boolean.class);
                    m.setAccessible(true);
                    m.invoke(child, 100_000.0, false);
                    ZitiMc.LOG.info("[shots] scrolled {}", child.getClass().getName());
                    return;
                } catch (NoSuchMethodException ignored) {
                    // try the superclass
                } catch (ReflectiveOperationException e) {
                    throw new RuntimeException(e);
                }
            }
        }
        ZitiMc.LOG.warn("[shots] no scrollable list on {}", screen.getClass().getName());
    }

    /** Saves the screen at GUI scale 2, then 3, then puts 2 back. */
    private void shot(Minecraft mc, String name) {
        shot(mc, name, null);
    }

    /** Same, running {@code perScale} after each scale change, for screens that keep their first layout. */
    private void shot(Minecraft mc, String name, Runnable perScale) {
        for (int scale : new int[] {2, 3}) {
            step("scale " + scale, () -> true, () -> {
                mc.options.guiScale().set(scale);
                mc.resizeDisplay();
            }, 6);
            // After a few frames, so a list knows its height before it is scrolled.
            if (perScale != null) step("prepare " + name + " g" + scale, () -> true, perScale, 6);
            step("shot " + name + " g" + scale, () -> true, () -> Screenshot.grab(mc.gameDirectory,
                "shots-" + name + "-g" + scale + ".png", mc.getMainRenderTarget(), 1,
                m -> ZitiMc.LOG.info("[shots] {}", m.getString())), 4);
        }
        step("scale back", () -> true, () -> {
            mc.options.guiScale().set(2);
            mc.resizeDisplay();
        }, 2);
    }

    private void edit(Minecraft mc, String name, String serverName, String ip, Network network) {
        step("open " + name, () -> true, () -> {
            ServerData d = server(serverName, ip, network, null);
            mc.setScreen(new ManageServerScreen(new JoinMultiplayerScreen(new TitleScreen()),
                Component.literal(network == null ? "Add Server" : "Edit Server Info"),
                b -> {}, d));
        }, 10);
        shot(mc, name);
    }

    private void host(Minecraft mc, String name, Network network, boolean open, List<String> emails) {
        step("open " + name, () -> true, () -> {
            ZitiMcConfig cfg = ZitiMc.config();
            reset(cfg);
            cfg.lanNetwork = network.id;
            cfg.zrok2ShareOpen = open;
            cfg.zrok2AccessGrants = new ArrayList<>(emails);
            mc.setScreen(new ShareToLanScreen(new PauseScreen(true)));
        }, 10);
        shot(mc, name);
    }

    /**
     * Identity JSON with a new self-signed EC key, made with the JDK's keytool, for a
     * controller that is not there. The mod's identity check parses the key and certificates, so
     * the screens treat it as a real identity; nothing answers at that address.
     */
    private static String fakeIdentity(Path dir) throws Exception {
        Path p12 = dir.resolve("shots-key.p12");
        Files.deleteIfExists(p12);
        char[] pass = "shotspass".toCharArray();
        Process keytool = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "keytool").toString(),
            "-genkeypair", "-alias", "shots", "-keyalg", "EC", "-groupname", "secp256r1", "-dname", "CN=shots",
            "-validity", "3650", "-storetype", "PKCS12", "-keystore", p12.toString(), "-storepass", new String(pass))
            .redirectErrorStream(true).start();
        keytool.getInputStream().readAllBytes();
        if (keytool.waitFor() != 0) throw new java.io.IOException("keytool could not make the shots key");
        java.security.KeyStore ks = java.security.KeyStore.getInstance("PKCS12");
        try (java.io.InputStream in = Files.newInputStream(p12)) {
            ks.load(in, pass);
        }
        Files.delete(p12);
        String cert = pem("CERTIFICATE", ks.getCertificate("shots").getEncoded());
        com.google.gson.JsonObject id = new com.google.gson.JsonObject();
        id.addProperty("key", "pem:" + pem("PRIVATE KEY", ks.getKey("shots", pass).getEncoded()));
        id.addProperty("cert", "pem:" + cert);
        id.addProperty("ca", "pem:" + cert);
        com.google.gson.JsonObject o = new com.google.gson.JsonObject();
        // Port 1 on this machine refuses at once, so a load that reaches the SDK fails fast.
        o.addProperty("ztAPI", "https://127.0.0.1:1");
        o.add("id", id);
        return o.toString();
    }

    private static String pem(String type, byte[] der) {
        return "-----BEGIN " + type + "-----\n"
            + java.util.Base64.getMimeEncoder(64, new byte[] {'\n'}).encodeToString(der)
            + "\n-----END " + type + "-----\n";
    }
}
