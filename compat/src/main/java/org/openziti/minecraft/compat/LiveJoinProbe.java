package org.openziti.minecraft.compat;

import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;

import java.io.File;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.function.Consumer;

/**
 * A real join of a live zrok share through the mod (-Dopenziti.compat.join=<share>): a server entry on the zrok
 * network, connected the way the multiplayer screen does. ConnectScreen.startConnecting and ServerData change shape
 * between versions, so both are found by parameter types.
 */
final class LiveJoinProbe {
    private LiveJoinProbe() {}

    static String share() {
        String s = System.getProperty("openziti.compat.join");
        return s == null || s.isBlank() ? null : s.trim();
    }

    /** -Dopenziti.compat.lanHost=<share name>: open the probe's world to LAN on zrok as that reserved share. */
    static String lanHostName() {
        String s = System.getProperty("openziti.compat.lanHost");
        return s == null || s.isBlank() ? null : s.trim();
    }

    /**
     * What the Open to LAN screen's Start does on the zrok network: the network and share name in the config,
     * ZitiMc.setLanHost(ZROK), then IntegratedServer.publishServer(GameType, boolean, int).
     */
    static void hostLan(Minecraft mc, String shareName) throws Exception {
        Class<?> zitiMc = Class.forName("org.openziti.minecraft.ZitiMc");
        Class<?> network = Class.forName("org.openziti.minecraft.net.Network");
        Object chosen = network.getMethod("valueOf", String.class).invoke(null, Serving.network());
        Object cfg = zitiMc.getMethod("config").invoke(null);
        cfg.getClass().getField("lanNetwork").set(cfg, network.getField("id").get(chosen));
        // On OpenZiti the name is the service to bind; on zrok, the reserved share.
        cfg.getClass().getField("OPENZITI".equals(Serving.network()) ? "serviceName" : "zrok2ShareName")
            .set(cfg, shareName);
        cfg.getClass().getField("zrok2ShareOpen").set(cfg, false);
        cfg.getClass().getField("zrok2AccessGrants").set(cfg, new java.util.ArrayList<String>());
        zitiMc.getMethod("setLanHost", network).invoke(null, chosen);
        net.minecraft.client.server.IntegratedServer server = mc.getSingleplayerServer();
        // The harness's players are offline dev accounts, which an online-mode host turns away ("Invalid session"),
        // as the dedicated server's online-mode=false does not.
        server.setUsesAuthentication(false);
        int port = net.minecraft.util.HttpUtil.getAvailablePort();
        for (Method m : server.getClass().getMethods()) {
            Class<?>[] t = m.getParameterTypes();
            if (t.length == 3 && t[0] == net.minecraft.world.level.GameType.class && t[1] == boolean.class
                && t[2] == int.class) {
                Object ok = m.invoke(server, net.minecraft.world.level.GameType.SURVIVAL, false, port);
                CompatChecks.LOG.info("compat lan-host: publishServer on port {} answered {}", port, ok);
                return;
            }
        }
        throw new IllegalStateException("no IntegratedServer.publishServer(GameType, boolean, int)");
    }

    /** The TCP port the world was published on (vanilla's LAN port); overlay hosting must never listen on it. */
    static int lanPort(Minecraft mc) {
        net.minecraft.client.server.IntegratedServer server = mc.getSingleplayerServer();
        return server == null ? -1 : server.getPort();
    }

    /** Null when a plain TCP connect to the LAN port on this machine is refused, otherwise what happened. */
    static String tcpAnswer(int port) {
        if (port <= 0) return "the world has no published port (" + port + ")";
        try (java.net.Socket s = new java.net.Socket()) {
            s.connect(new java.net.InetSocketAddress(java.net.InetAddress.getLoopbackAddress(), port), 2000);
            return "TCP connect to port " + port + " was accepted";
        } catch (java.net.ConnectException refused) {
            return null;
        } catch (Exception e) {
            return "TCP connect to port " + port + " was not refused: " + e;
        }
    }

    /** -Dopenziti.compat.addServer=<name>=<address>: a servers.dat entry to save (the upgrade test). */
    static String addServer() {
        String s = System.getProperty("openziti.compat.addServer");
        return s == null || s.isBlank() ? null : s.trim();
    }

    /** -Dopenziti.compat.joinSaved=<name>: the servers.dat entry to join, with whatever network it has saved. */
    static String savedName() {
        String s = System.getProperty("openziti.compat.joinSaved");
        return s == null || s.isBlank() ? null : s.trim();
    }

    static String target() {
        return savedName() != null ? "saved server '" + savedName() + "'" : share();
    }

    static void connectTarget(Minecraft mc) throws Exception {
        if (savedName() != null) connectSaved(mc, savedName());
        else connect(mc, share());
    }

    /** Adds the entry the way Add Server's Done does: ServerList.add, then save. Replaces one with the same name. */
    static void addSavedServer(Minecraft mc, String spec) throws Exception {
        int eq = spec.indexOf('=');
        String name = spec.substring(0, eq), ip = spec.substring(eq + 1);
        net.minecraft.client.multiplayer.ServerList list = new net.minecraft.client.multiplayer.ServerList(mc);
        list.load();
        for (int i = 0; i < list.size(); i++) {
            if (name.equals(list.get(i).name)) {
                CompatChecks.record("add-server", true, "'" + name + "' already saved as " + list.get(i).ip);
                return;
            }
        }
        ServerData data = serverData(ip);
        data.name = name;
        // add(ServerData) up to 1.20.2, add(ServerData, boolean hidden) after; names are intermediary at runtime, and
        // remove(ServerData) has the same shape, so the one that grew the list is add. The static
        // saveSingleServer(ServerData) has that shape too, and it saves a copy of the list read from disk later on
        // an IO thread, which can land after this save and drop the new entry: instance methods only, and the
        // two-argument add first.
        Method[] methods = list.getClass().getMethods();
        java.util.Arrays.sort(methods, java.util.Comparator.comparingInt((Method m) -> -m.getParameterCount()));
        for (Method m : methods) {
            Class<?>[] t = m.getParameterTypes();
            if (Modifier.isStatic(m.getModifiers())) continue;
            if (m.getReturnType() != void.class || t.length < 1 || t[0] != ServerData.class) continue;
            int before = list.size();
            if (t.length == 1) m.invoke(list, data);
            else if (t.length == 2 && t[1] == boolean.class) m.invoke(list, data, false);
            else continue;
            if (list.size() == before) continue;
            list.save();
            CompatChecks.record("add-server", true, "saved '" + name + "' as " + ip);
            return;
        }
        throw new IllegalStateException("no ServerList.add(ServerData[, boolean])");
    }

    static void connectSaved(Minecraft mc, String name) throws Exception {
        net.minecraft.client.multiplayer.ServerList list = new net.minecraft.client.multiplayer.ServerList(mc);
        list.load();
        for (int i = 0; i < list.size(); i++) {
            ServerData d = list.get(i);
            if (name.equals(d.name)) {
                startConnecting(mc, ServerAddress.parseString(d.ip), d);
                return;
            }
        }
        throw new IllegalStateException("no saved server named '" + name + "'");
    }

    static void connect(Minecraft mc, String share) throws Exception {
        ServerData data = serverData(share);
        Class<?> network = Class.forName("org.openziti.minecraft.net.Network");
        Object chosen = network.getMethod("valueOf", String.class).invoke(null, Serving.network());
        data.getClass().getMethod("openziti$setNetwork", network).invoke(data, chosen);
        startConnecting(mc, ServerAddress.parseString(share), data);
    }

    private static void startConnecting(Minecraft mc, ServerAddress address, ServerData data) throws Exception {
        Screen parent = new JoinMultiplayerScreen(new TitleScreen());
        for (Method m : ConnectScreen.class.getMethods()) {
            if (!Modifier.isStatic(m.getModifiers()) || m.getReturnType() != void.class) continue;
            Class<?>[] t = m.getParameterTypes();
            if (t.length < 5 || t[0] != Screen.class || t[1] != Minecraft.class || t[2] != ServerAddress.class
                || t[3] != ServerData.class || t[4] != boolean.class) continue;
            Object[] args = new Object[t.length];
            args[0] = parent;
            args[1] = mc;
            args[2] = address;
            args[3] = data;
            args[4] = Boolean.FALSE;
            // Anything after (TransferState from 1.20.5) is null for a fresh join.
            m.invoke(null, args);
            return;
        }
        throw new IllegalStateException("no ConnectScreen.startConnecting(Screen, Minecraft, ServerAddress, ServerData, boolean, ...)");
    }

    /** ServerData(name, ip, lan) up to 1.20.1, ServerData(name, ip, Type) after; Type.OTHER is the last constant. */
    private static ServerData serverData(String ip) throws Exception {
        for (Constructor<?> c : ServerData.class.getConstructors()) {
            Class<?>[] t = c.getParameterTypes();
            if (t.length != 3 || t[0] != String.class || t[1] != String.class) continue;
            Object third = t[2] == boolean.class ? Boolean.FALSE
                : t[2].isEnum() ? t[2].getEnumConstants()[t[2].getEnumConstants().length - 1] : null;
            if (third != null) return (ServerData) c.newInstance("Live zrok", ip, third);
        }
        throw new IllegalStateException("no ServerData(String, String, ...) constructor");
    }

    /**
     * The screen and every text it holds: DisconnectedScreen keeps its reason as a Component field up to 1.20.4 and
     * inside a DisconnectionDetails record after.
     */
    static String describe(Screen s) {
        if (s == null) return "screen none";
        StringBuilder b = new StringBuilder("screen ").append(s.getClass().getName()).append(" \"")
            .append(s.getTitle().getString()).append('"');
        for (Class<?> c = s.getClass(); c != null && c != Screen.class; c = c.getSuperclass()) {
            for (java.lang.reflect.Field f : c.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers())) continue;
                try {
                    f.setAccessible(true);
                    Object v = f.get(s);
                    if (v instanceof net.minecraft.network.chat.Component t) {
                        b.append(" | ").append(t.getString());
                    } else if (v != null && v.getClass().isRecord()) {
                        for (var rc : v.getClass().getRecordComponents()) {
                            Object x = rc.getAccessor().invoke(v);
                            if (x instanceof net.minecraft.network.chat.Component t) b.append(" | ").append(t.getString());
                        }
                    }
                } catch (Throwable ignored) {
                    // best effort
                }
            }
        }
        return b.toString();
    }

    /** Best effort: presses and releases F3 on the keyboard handler, so the debug screen shows in the screenshot. */
    static void showF3(Minecraft mc) {
        try {
            Object kb = mc.keyboardHandler;
            Object win = mc.getWindow();
            long window = 0;
            for (Method m : win.getClass().getMethods()) {
                if (m.getParameterCount() == 0 && m.getReturnType() == long.class && !Modifier.isStatic(m.getModifiers())) {
                    window = (Long) m.invoke(win);
                    break;
                }
            }
            for (Method m : kb.getClass().getDeclaredMethods()) {
                Class<?>[] t = m.getParameterTypes();
                if (Modifier.isStatic(m.getModifiers()) || m.getReturnType() != void.class || t.length != 5
                    || t[0] != long.class || t[1] != int.class || t[2] != int.class || t[3] != int.class
                    || t[4] != int.class) continue;
                m.setAccessible(true);
                m.invoke(kb, window, 292, 0, 1, 0);
                m.invoke(kb, window, 292, 0, 0, 0);
                CompatChecks.LOG.info("compat live-join: pressed F3 through {}", m.getName());
                return;
            }
            CompatChecks.LOG.warn("compat live-join: no key handler found for F3");
        } catch (Throwable t) {
            CompatChecks.LOG.warn("compat live-join: F3 failed: {}", t.toString());
        }
    }

    /** Minecraft.getMainRenderTarget() up to 26.2, GameRenderer.mainRenderTarget() from 26.3. */
    private static Object mainRenderTarget(Minecraft mc) throws Exception {
        for (Object owner : new Object[] {mc, mc.gameRenderer}) {
            for (Method m : owner.getClass().getMethods()) {
                if (m.getParameterCount() == 0 && m.getReturnType().getSimpleName().equals("RenderTarget")) {
                    return m.invoke(owner);
                }
            }
        }
        return null;
    }

    /** Best effort: Screenshot.grab(File gameDir, RenderTarget, Consumer<Component>) where this version has it. */
    static void screenshot(Minecraft mc) {
        try {
            Object target = mainRenderTarget(mc);
            if (target == null) {
                CompatChecks.LOG.warn("compat live-join: no main render target found for a screenshot");
                return;
            }
            for (Method m : Screenshot.class.getMethods()) {
                Class<?>[] t = m.getParameterTypes();
                if (!Modifier.isStatic(m.getModifiers()) || t.length != 3 || t[0] != File.class
                    || t[2] != Consumer.class || !t[1].isInstance(target)) continue;
                Consumer<Object> log = msg -> CompatChecks.LOG.info("compat live-join screenshot: {}", msg);
                m.invoke(null, mc.gameDirectory, target, log);
                return;
            }
            CompatChecks.LOG.warn("compat live-join: no Screenshot.grab(File, RenderTarget, Consumer) here");
        } catch (Throwable t) {
            CompatChecks.LOG.warn("compat live-join: screenshot failed: {}", t.toString());
        }
    }
}
