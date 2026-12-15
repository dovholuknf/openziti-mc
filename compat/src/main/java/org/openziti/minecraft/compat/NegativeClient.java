package org.openziti.minecraft.compat;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Client-side offline failure scenarios (-Pnegative=client): a servers.dat in bad shapes (7.2), and Open to LAN
 * cancelled or pressed twice with an overlay that cannot bind (7.4). See NEGATIVE-TESTS.md.
 */
final class NegativeClient {
    private NegativeClient() {}

    // ---- NBT, by hand, so a bad file can be exactly as bad as intended ----------------------------------------

    private static byte[] str(String name, String value) throws IOException {
        return tag(8, name, out -> out.writeUTF(value));
    }

    private static byte[] intTag(String name, int value) throws IOException {
        return tag(3, name, out -> out.writeInt(value));
    }

    private static byte[] compoundTag(String name, byte[]... tags) throws IOException {
        return tag(10, name, out -> {
            for (byte[] t : tags) out.write(t);
            out.writeByte(0);
        });
    }

    private interface Payload {
        void write(DataOutputStream out) throws IOException;
    }

    private static byte[] tag(int type, String name, Payload p) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(b);
        out.writeByte(type);
        out.writeUTF(name);
        p.write(out);
        return b.toByteArray();
    }

    /** A compound entry as a list element: tags then the end byte, no header. */
    private static byte[] entry(byte[]... tags) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        for (byte[] t : tags) b.write(t);
        b.write(0);
        return b.toByteArray();
    }

    private static byte[] file(int elemType, byte[]... elements) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(b);
        out.writeByte(10);
        out.writeUTF("");
        out.writeByte(9);
        out.writeUTF("servers");
        out.writeByte(elemType);
        out.writeInt(elements.length);
        for (byte[] e : elements) out.write(e);
        out.writeByte(0);
        return b.toByteArray();
    }

    // ---- 7.2 servers.dat ---------------------------------------------------------------------------------------

    private static net.minecraft.client.multiplayer.ServerList serverList(Minecraft mc) {
        return new net.minecraft.client.multiplayer.ServerList(mc);
    }

    private static String nameOf(net.minecraft.client.multiplayer.ServerList list, int i) {
        try {
            return String.valueOf(list.get(i).name);
        } catch (Throwable t) {
            return "?";
        }
    }

    private static String networkId() {
        try {
            Class<?> n = Class.forName("org.openziti.minecraft.net.Network");
            return (String) n.getField("id").get(n.getField("OPENZITI").get(null));
        } catch (Throwable t) {
            return "OPENZITI";
        }
    }

    /** Writes each variant to servers.dat in turn and loads it the way the multiplayer screen does. */
    static void serversDat(Minecraft mc) {
        Path dat = FabricLoader.getInstance().getGameDir().resolve("servers.dat");
        try {
            // What the harness left there before launch (garbage, for the startup path), as the game now sees it.
            if (Files.exists(dat)) {
                load(mc, "neg-servers-prelaunch", "7.2 file as launched (" + Files.size(dat) + " bytes)", -1, null);
            }
            byte[] good = file(10, entry(str("name", "neg-good"), str("ip", "good.example:25565")));
            byte[] two = file(10, entry(str("name", "neg-a"), str("ip", "a.example")),
                entry(str("name", "neg-b"), str("ip", "b.example")));
            variant(mc, dat, "empty", new byte[0], -1, null);
            variant(mc, dat, "truncated", java.util.Arrays.copyOf(two, two.length / 2), -1, null);
            variant(mc, dat, "garbage", "this is not nbt at all\u0000\u00ff\u00fe".getBytes(StandardCharsets.ISO_8859_1),
                -1, null);
            variant(mc, dat, "root-not-compound", new byte[] {9, 0, 0, 0, 0, 0, 0, 0, 0}, -1, null);
            variant(mc, dat, "servers-of-ints", file(3, new byte[] {0, 0, 0, 1}, new byte[] {0, 0, 0, 2}), -1, null);
            variant(mc, dat, "valid", good, 1, "neg-good");
            // Mod keys of the wrong type, an unknown network, entries with no ip: the good entry must survive.
            variant(mc, dat, "bad-mod-tags", file(10,
                entry(str("name", "neg-int-network"), str("ip", "x.example"), intTag("openzitiNetwork", 7)),
                entry(str("name", "neg-compound-identity"), str("ip", "y.example"), str("openzitiNetwork", networkId()),
                    compoundTag("openzitiIdentity", str("a", "b"))),
                entry(str("name", "neg-bogus-network"), str("ip", "z.example"), str("openzitiNetwork", "NOPE")),
                entry(str("name", "neg-no-ip")),
                entry(str("name", "neg-good"), str("ip", "good.example:25565"), str("openzitiNetwork", networkId()),
                    str("openzitiIdentity", "some-identity"))), 1, "neg-good");
            // Leave the bad-tags file in place: the multiplayer screen opens next and loads it.
        } catch (Throwable t) {
            CompatChecks.record("neg-servers-dat-harness", false, CompatChecks.rootCause(t));
        }
    }

    private static void variant(Minecraft mc, Path dat, String name, byte[] bytes, int minEntries, String mustHave)
        throws IOException {
        Files.write(dat, bytes);
        load(mc, "neg-servers-dat-" + name, "7.2 servers.dat " + name + " (" + bytes.length + " bytes)", minEntries,
            mustHave);
    }

    /** minEntries < 0: only that nothing is thrown. */
    private static void load(Minecraft mc, String check, String what, int minEntries, String mustHave) {
        try {
            net.minecraft.client.multiplayer.ServerList list = serverList(mc);
            list.load();
            int n = list.size();
            boolean has = mustHave == null;
            for (int i = 0; i < n && !has; i++) has = mustHave.equals(nameOf(list, i));
            boolean ok = n >= Math.max(minEntries, 0) && has;
            CompatChecks.record(check, ok, what + ": loaded " + n + " entries"
                + (mustHave == null ? "" : has ? ", '" + mustHave + "' kept" : ", '" + mustHave + "' LOST"));
        } catch (Throwable t) {
            CompatChecks.record(check, false, what + ": load threw " + CompatChecks.rootCause(t));
        }
    }

    // ---- 7.4 Open to LAN ---------------------------------------------------------------------------------------

    private static Object cfg() throws Exception {
        return Class.forName("org.openziti.minecraft.ZitiMc").getMethod("config").invoke(null);
    }

    private static Object zitiMc(String method) throws Exception {
        return Class.forName("org.openziti.minecraft.ZitiMc").getMethod(method).invoke(null);
    }

    private static String lanNetwork() throws Exception {
        Object c = cfg();
        return String.valueOf(c.getClass().getField("lanNetwork").get(c));
    }

    /** The Open to LAN screen shown and closed without Start: nothing changed, nothing hosted. */
    static void lanCancelled(Minecraft mc, Screen screen) {
        try {
            String before = lanNetwork();
            Screens.open(mc, null);
            boolean overlay = (boolean) zitiMc("hostingOnOverlay");
            int port = LiveJoinProbe.lanPort(mc);
            String tcp = LiveJoinProbe.tcpAnswer(port);
            String after = lanNetwork();
            boolean published = mc.getSingleplayerServer() != null && mc.getSingleplayerServer().isPublished();
            CompatChecks.record("neg-lan-cancelled", before.equals(after) && !overlay && !published && mc.level != null,
                "7.4 closed without Start: lanNetwork " + before + " -> " + after + ", hostingOnOverlay " + overlay
                    + ", published " + published + ", world " + (mc.level != null ? "running" : "GONE") + ", port "
                    + port + (tcp == null ? " refuses TCP" : " " + tcp));
        } catch (Throwable t) {
            CompatChecks.record("neg-lan-cancelled", false, CompatChecks.rootCause(t));
        }
    }

    /**
     * Start pressed on OpenZiti whose controller is down, twice. The host error is what the player sees; the world
     * must keep running, nothing may listen on plain TCP, and the second press must behave as the first.
     */
    static void lanTwice(Minecraft mc) {
        try {
            Path dir = FabricLoader.getInstance().getGameDir().resolve("negative");
            Files.createDirectories(dir);
            Path id = dir.resolve("client-dead-identity.json");
            Files.writeString(id, NegativeProbe.deadIdentityJson(), StandardCharsets.UTF_8);
            Object c = cfg();
            c.getClass().getField("identityPath").set(c, id.toString());
            System.setProperty("openziti.compat.network", "OPENZITI");
            List<String> errors = new ArrayList<>();
            Class.forName("org.openziti.minecraft.ZitiMc").getMethod("setHostErrorSink", java.util.function.Consumer.class)
                .invoke(null, (java.util.function.Consumer<String>) errors::add);
            // The Open to LAN screen prepares the host off the render thread before it presses Start: do the same.
            Class<?> zm = Class.forName("org.openziti.minecraft.ZitiMc");
            Object request = zm.getMethod("hostRequest").invoke(null);
            Object net = Class.forName("org.openziti.minecraft.net.Network").getField("OPENZITI").get(null);
            java.util.concurrent.CompletableFuture.runAsync(() -> {
                try {
                    zm.getMethod("prepareHost", net.getClass(), request.getClass()).invoke(null, net, request);
                } catch (Throwable ignored) {
                    // a dead controller: the Start below reports it
                }
            }).get(60, java.util.concurrent.TimeUnit.SECONDS);
            for (int round = 1; round <= 2; round++) {
                int before = errors.size();
                long t0 = System.currentTimeMillis();
                String thrown = null;
                try {
                    LanScreens.startOpenZiti(mc, "neg-lan");
                } catch (Throwable t) {
                    thrown = CompatChecks.rootCause(t);
                }
                long ms = System.currentTimeMillis() - t0;
                boolean overlay = (boolean) zitiMc("hostingOnOverlay");
                int port = LiveJoinProbe.lanPort(mc);
                String tcp = LiveJoinProbe.tcpAnswer(port);
                boolean published = mc.getSingleplayerServer() != null && mc.getSingleplayerServer().isPublished();
                String msg = errors.size() > before ? errors.get(errors.size() - 1) : null;
                boolean readable = msg != null && !msg.isBlank() && !msg.contains("null") && !msg.contains("Exception")
                    && (msg.contains("controller") || msg.contains("reach"));
                CompatChecks.record("neg-lan-start-fails-" + round, thrown == null && !overlay && (port <= 0 || tcp == null) && readable && ms < 10000
                    && mc.level != null,
                    "7.4 Start #" + round + " with a dead controller took " + ms + "ms on the client thread (a UI freeze past 10 s fails); "
                        + (thrown != null ? "THREW " + thrown : "returned") + "; hostingOnOverlay " + overlay
                        + ", published " + published + ", port " + port + (tcp == null ? " refuses TCP" : " " + tcp)
                        + ", error shown: " + (msg == null ? "NONE" : "'" + msg + "'")
                        + ", world " + (mc.level != null ? "running" : "GONE"));
            }
        } catch (Throwable t) {
            CompatChecks.record("neg-lan-twice", false, CompatChecks.rootCause(t));
        }
    }
}
