package org.openziti.minecraft.voice.svc;

import org.openziti.minecraft.ModLog;
import de.maxhenkel.voicechat.api.RawUdpPacket;
import de.maxhenkel.voicechat.api.VoicechatSocket;
import org.openziti.minecraft.voice.VoiceHost;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.SocketAddress;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * Simple Voice Chat's server socket while this mod hosts. It is Simple Voice Chat's own UDP socket plus the players
 * whose voice arrives through the OpenZiti or zrok tunnel ({@link VoiceHost}). Both feed one queue that Simple Voice
 * Chat reads.
 *
 * <p>Voice is no wider open than the game. A dedicated server that hosts on OpenZiti or zrok (vanilla TCP closed)
 * binds its UDP socket to loopback only. An integrated server binds as Simple Voice Chat asks (its own player needs
 * it, and whether the world opens to LAN over Ziti or plain TCP is only known later), and once it listens on Ziti
 * only it drops every UDP datagram that is not from loopback. If the UDP bind fails, voice over the tunnel still
 * works.
 */
public final class ZitiVoiceServerSocket implements VoicechatSocket, VoiceHost.Sink {

    private static final int QUEUE = 4096;

    private final BlockingQueue<RawUdpPacket> queue = new ArrayBlockingQueue<>(QUEUE);
    private final boolean loopbackOnly;
    private final Object lock = new Object();
    private DatagramSocket socket; // guarded by lock
    private boolean opened; // guarded by lock
    private int requestedPort;
    private volatile boolean closed;

    /** @param loopbackOnly bind UDP to loopback only (a dedicated server hosting on OpenZiti or zrok) */
    public ZitiVoiceServerSocket(boolean loopbackOnly) {
        this.loopbackOnly = loopbackOnly;
    }

    @Override
    public void open(int port, String bindAddress) throws Exception {
        synchronized (lock) {
            if (closed) throw new IOException("voice chat socket closed");
            if (opened) throw new IllegalStateException("Socket already opened");
            opened = true;
            requestedPort = port;
            InetAddress address = loopbackOnly ? InetAddress.getLoopbackAddress() : bindAddress(bindAddress);
            try {
                DatagramSocket s = new DatagramSocket(port, address);
                socket = s;
                Thread reader = new Thread(() -> readUdp(s), "openziti-voice-udp");
                reader.setDaemon(true);
                reader.start();
                ModLog.LOG.info("Simple Voice Chat runs on the OpenZiti MC socket (UDP {}:{}, plus voice over "
                    + "OpenZiti/zrok)", loopbackOnly ? "loopback" : "port", s.getLocalPort());
            } catch (IOException e) {
                ModLog.LOG.warn("Simple Voice Chat UDP port {} not available ({}); voice over OpenZiti/zrok only",
                    port, e.toString());
            }
            VoiceHost.setSink(this);
        }
    }

    private static InetAddress bindAddress(String bindAddress) {
        if (bindAddress == null || bindAddress.isEmpty()) return null;
        try {
            return InetAddress.getByName(bindAddress);
        } catch (IOException e) {
            ModLog.LOG.warn("Voice chat bind address '{}' not usable; binding to every address", bindAddress);
            return null;
        }
    }

    private void readUdp(DatagramSocket s) {
        byte[] buffer = new byte[4096];
        while (!s.isClosed()) {
            try {
                DatagramPacket p = new DatagramPacket(buffer, buffer.length);
                s.receive(p);
                // Simple Voice Chat drops a datagram that fills its 4096-byte buffer; do the same.
                if (p.getLength() >= buffer.length) continue;
                if (VoiceHost.overlayOnly() && !p.getAddress().isLoopbackAddress()) continue;
                byte[] data = new byte[p.getLength()];
                System.arraycopy(p.getData(), p.getOffset(), data, 0, p.getLength());
                queue.offer(new Packet(data, p.getSocketAddress()));
            } catch (IOException e) {
                if (!s.isClosed()) ModLog.LOG.debug("Voice chat UDP read failed: {}", e.toString());
            }
        }
    }

    @Override
    public void receive(byte[] data, SocketAddress from) {
        queue.offer(new Packet(data, from));
    }

    @Override
    public Boolean playerConnected(SocketAddress address) {
        return SvcInternals.playerConnected(address);
    }

    @Override
    public long idleMs() {
        return SvcInternals.silentPlayerMs();
    }

    @Override
    public RawUdpPacket read() throws Exception {
        while (!closed) {
            RawUdpPacket p = queue.poll(250, TimeUnit.MILLISECONDS);
            if (p != null) return p;
        }
        throw new IOException("voice chat socket closed");
    }

    @Override
    public void send(byte[] data, SocketAddress address) throws Exception {
        if (VoiceHost.send(address, data)) return;
        DatagramSocket s;
        synchronized (lock) {
            s = socket;
        }
        if (s == null || s.isClosed()) return;
        s.send(new DatagramPacket(data, data.length, address));
    }

    @Override
    public int getLocalPort() {
        synchronized (lock) {
            return socket != null ? socket.getLocalPort() : requestedPort;
        }
    }

    @Override
    public void close() {
        synchronized (lock) {
            closed = true;
            VoiceHost.clearSink(this);
            if (socket != null) {
                try {
                    socket.close();
                } catch (Exception | LinkageError ignored) {
                    // Some JDKs throw an Error closing a datagram socket.
                }
            }
        }
    }

    @Override
    public boolean isClosed() {
        return closed;
    }

    static final class Packet implements RawUdpPacket {
        private final byte[] data;
        private final SocketAddress from;
        private final long timestamp = System.currentTimeMillis();

        Packet(byte[] data, SocketAddress from) {
            this.data = data;
            this.from = from;
        }

        @Override
        public byte[] getData() {
            return data;
        }

        @Override
        public long getTimestamp() {
            return timestamp;
        }

        @Override
        public SocketAddress getSocketAddress() {
            return from;
        }
    }
}
