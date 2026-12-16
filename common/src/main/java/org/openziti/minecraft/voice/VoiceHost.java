package org.openziti.minecraft.voice;

import org.openziti.minecraft.ModLog;
import io.netty.buffer.Unpooled;
import io.netty.channel.Channel;
import org.openziti.minecraft.ZitiMc;
import org.openziti.netty.ZitiChannel;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.net.UnknownHostException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Host side of the voice tunnel. Each voice connection that reaches the hosted service gets an address of its own,
 * which Simple Voice Chat's server sees as the player's UDP source. Datagrams from the tunnel go to the {@link Sink}
 * (the mod's socket inside Simple Voice Chat) that accepted the tunnel; datagrams Simple Voice Chat sends to that
 * address go back down the tunnel. Nothing here touches Simple Voice Chat's classes, so it loads without that mod.
 *
 * <p>A tunnel is closed when no Simple Voice Chat player connects on it within {@link #AUTH_DEADLINE_MS} (the
 * sink confirms that from Simple Voice Chat's own list of authenticated, connection-checked players; a reply alone
 * proves nothing, since Simple Voice Chat answers pings from anyone), when nothing arrives for the idle time (before
 * the player is confirmed {@link #IDLE_MS}, after it the sink's, which follows Simple Voice Chat's keep-alive), when
 * Simple Voice Chat drops a confirmed player (logout, keep-alive timeout), and
 * when its writes stall ({@link #WRITE_STALL_MS}). Writes are bounded: past {@link #MAX_PENDING} unsent datagrams,
 * new ones are dropped, as UDP would drop them.
 */
public final class VoiceHost {

    /** Receives tunnelled datagrams; the mod's Simple Voice Chat server socket. */
    public interface Sink {
        void receive(byte[] data, SocketAddress from);

        /**
         * True when Simple Voice Chat holds a connected (authenticated and connection-checked) player at
         * {@code address}, false when it does not, null when it cannot tell.
         */
        default Boolean playerConnected(SocketAddress address) {
            return null;
        }

        /** How long a tunnel with a confirmed player may stay silent. */
        default long idleMs() {
            return IDLE_MS;
        }
    }

    static final long AUTH_DEADLINE_MS = 30_000;
    static final long IDLE_MS = 30_000;
    static final long WRITE_STALL_MS = 5_000;
    static final int MAX_PENDING = 64;

    private static final Map<SocketAddress, Tunnel> TUNNELS = new ConcurrentHashMap<>();
    private static final AtomicInteger NEXT = new AtomicInteger();
    private static Sink sink; // guarded by VoiceHost.class
    private static ScheduledExecutorService watchdog; // guarded by VoiceHost.class
    /** Closes Ziti connections off the caller's thread: a close can wait on the SDK. */
    private static final ExecutorService CLOSER = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "openziti-voice-close");
        t.setDaemon(true);
        return t;
    });

    private VoiceHost() {}

    /**
     * Set while Simple Voice Chat's server runs on the mod's socket; null when it stops. Tunnels belong to the sink
     * that accepted them, so a change closes every tunnel.
     */
    public static synchronized void setSink(Sink newSink) {
        if (sink == newSink) return;
        sink = newSink;
        closeAll();
    }

    /** Clears the sink if it is still {@code old}, and closes every tunnel. */
    public static synchronized void clearSink(Sink old) {
        if (sink == old) setSink(null);
    }

    /**
     * True while this server listens on OpenZiti or zrok only (vanilla TCP closed). Simple Voice Chat's UDP socket
     * then takes loopback datagrams only (the host's own player), so voice is no wider open than the game. Read from
     * the listener's own state, so it ends with the listener: Stop Hosting, a failed bind, or a plain TCP publish.
     */
    public static boolean overlayOnly() {
        return org.openziti.minecraft.ZitiMc.hostingOnOverlay();
    }

    /** Registers a voice tunnel and answers the address Simple Voice Chat knows it by; null when voice is off. */
    static synchronized SocketAddress open(Channel channel) {
        if (sink == null) return null;
        SocketAddress address = nextAddress();
        Tunnel tunnel = new Tunnel(address, channel, sink);
        TUNNELS.put(address, tunnel);
        channel.closeFuture().addListener(f -> {
            if (TUNNELS.remove(address, tunnel)) ModLog.LOG.info("Voice tunnel {} closed", address);
        });
        startWatchdog();
        return address;
    }

    static void receive(SocketAddress from, byte[] data) {
        Tunnel t = TUNNELS.get(from);
        if (t == null) return;
        t.lastIn = System.currentTimeMillis();
        t.sink.receive(data, from);
    }

    /** True when {@code address} is a tunnel; the datagram is then sent down it (or dropped if it closed). */
    public static boolean send(SocketAddress address, byte[] data) {
        if (!(address instanceof InetSocketAddress)) return false;
        Tunnel t = TUNNELS.get(address);
        if (t == null) return isTunnelAddress(address);
        t.send(data);
        return true;
    }

    /** Test hook: open tunnels. Called by {@code VoiceDemuxTest} and, by reflection, the compat {@code VoiceProbe}. */
    public static int tunnels() {
        return TUNNELS.size();
    }

    /**
     * Force-closes every tunnel before it leaves the map: a plain channel close waits on the event loop, which a write
     * stalled in the SDK holds, and once out of the map the watchdog could no longer free it.
     */
    private static void closeAll() {
        for (Tunnel t : TUNNELS.values()) {
            t.forceClose();
            TUNNELS.remove(t.address, t);
        }
    }

    private static void startWatchdog() {
        if (watchdog != null) return;
        watchdog = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "openziti-voice-watchdog");
            t.setDaemon(true);
            return t;
        });
        watchdog.scheduleWithFixedDelay(VoiceHost::check, 1, 1, TimeUnit.SECONDS);
    }

    /** Closes the tunnels that are past a deadline. Runs off the event loop, so a stalled write cannot stop it. */
    static void check() {
        long now = System.currentTimeMillis();
        for (Tunnel t : TUNNELS.values()) {
            String why = t.expired(now);
            if (why == null) continue;
            ModLog.LOG.info("Closing voice tunnel {}: {}", t.address, why);
            t.forceClose();
        }
    }

    /**
     * 127.77.x.y with a port: loopback, so nothing real ever sends from it over the Internet, and unique per tunnel
     * for this server's lifetime (the counter wraps after 2^31 tunnels).
     */
    static SocketAddress nextAddress() {
        int n = NEXT.getAndIncrement() & 0x7FFFFFFF;
        byte[] ip = {127, 77, (byte) (n >>> 8), (byte) n};
        int port = 1024 + ((n >>> 16) % 64000);
        try {
            return new InetSocketAddress(InetAddress.getByAddress(ip), port);
        } catch (UnknownHostException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Simple Voice Chat's server encrypts every packet to a player with that player's secret: 0xFF, then the payload
     * (IV and ciphertext, more than 24 bytes). Its only unencrypted reply, the ping answer, is exactly 24 bytes.
     */
    static boolean isEncrypted(byte[] data) {
        return data.length > 24 && data[0] == (byte) 0xFF;
    }

    private static boolean isTunnelAddress(SocketAddress address) {
        if (!(address instanceof InetSocketAddress a) || a.getAddress() == null) return false;
        byte[] ip = a.getAddress().getAddress();
        return ip.length == 4 && ip[0] == 127 && ip[1] == 77;
    }

    static final class Tunnel {
        final SocketAddress address;
        final Channel channel;
        final Sink sink;
        final long opened = System.currentTimeMillis();
        final AtomicInteger pending = new AtomicInteger();
        volatile long lastIn = opened;
        volatile long stallSince;
        /** Simple Voice Chat confirmed a connected player on this tunnel. */
        volatile boolean confirmed;
        /** Fallback when the sink cannot tell: Simple Voice Chat sent this tunnel an encrypted packet. */
        volatile boolean encryptedReply;

        Tunnel(SocketAddress address, Channel channel, Sink sink) {
            this.address = address;
            this.channel = channel;
            this.sink = sink;
        }

        void send(byte[] data) {
            if (data.length > VoiceTunnel.MAX_DATAGRAM || !channel.isActive()) return;
            if (isEncrypted(data)) encryptedReply = true;
            if (pending.get() >= MAX_PENDING) return;
            if (pending.getAndIncrement() == 0) stallSince = System.currentTimeMillis();
            channel.writeAndFlush(Unpooled.wrappedBuffer(VoiceTunnel.frame(data, 0, data.length))).addListener(f -> {
                pending.decrementAndGet();
                stallSince = System.currentTimeMillis();
                if (!f.isSuccess()) channel.close();
            });
        }

        String expired(long now) {
            Boolean connected = sink.playerConnected(address);
            if (confirmed) {
                // Simple Voice Chat dropped the player (logout or keep-alive timeout): the tunnel goes with it, or
                // its traffic, which Simple Voice Chat no longer accepts, would keep it open.
                if (Boolean.FALSE.equals(connected)) return "its Simple Voice Chat player is gone";
            } else {
                confirmed = connected != null ? connected : encryptedReply;
            }
            if (!confirmed && now - opened > AUTH_DEADLINE_MS) return "no Simple Voice Chat player connected on it";
            long idle = confirmed ? Math.max(IDLE_MS, sink.idleMs()) : IDLE_MS;
            if (now - lastIn > idle) return "nothing received for " + idle / 1000 + "s";
            if (pending.get() > 0 && now - stallSince > WRITE_STALL_MS) return "writes stalled";
            return null;
        }

        /**
         * Closes the Ziti connection under the channel (off this thread): a write blocked on it (the SDK waits for
         * each write on the event loop) then fails, which frees the event loop for the channel close and the game.
         */
        void forceClose() {
            if (channel instanceof ZitiChannel z) {
                CLOSER.execute(() -> {
                    try {
                        z.getPeer().close();
                    } catch (Exception | LinkageError ignored) {
                        // closing anyway
                    }
                });
            }
            channel.close();
        }
    }
}
