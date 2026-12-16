package org.openziti.minecraft.voice.svc;

import org.openziti.minecraft.ModLog;
import de.maxhenkel.voicechat.api.ClientVoicechatSocket;
import de.maxhenkel.voicechat.api.RawUdpPacket;
import org.openziti.ZitiAddress;
import org.openziti.ZitiContext;
import org.openziti.minecraft.ZitiMc;
import org.openziti.minecraft.address.ZitiSocketAddress;
import org.openziti.minecraft.voice.VoiceTunnel;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.SocketAddress;
import java.nio.channels.AsynchronousSocketChannel;
import java.nio.channels.Channels;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Simple Voice Chat's client socket when the game is connected over OpenZiti or zrok. Instead of UDP to the server's
 * address (which over Ziti is no address at all), it dials the same service the game dialed and carries each
 * datagram as a frame ({@link VoiceTunnel}). The host's mod hands those to Simple Voice Chat's server.
 *
 * <p>The dial runs on its own thread: Simple Voice Chat opens the socket on the game thread. Datagrams sent before
 * the tunnel is up are dropped, as UDP would; Simple Voice Chat resends its authentication until it is answered.
 */
public final class ZitiVoiceClientSocket implements ClientVoicechatSocket {

    private static final long DIAL_TIMEOUT_SECONDS = org.openziti.minecraft.Timeouts.DIAL.toSeconds();

    private final ZitiSocketAddress server;
    private final CompletableFuture<Void> ready = new CompletableFuture<>();
    private final AtomicReference<AsynchronousSocketChannel> channel = new AtomicReference<>();
    private final AtomicLong framesIn = new AtomicLong();
    private final Object writeLock = new Object();
    private volatile OutputStream out;
    private volatile DataInputStream in;
    private volatile SocketAddress lastDestination;
    private volatile boolean closed;
    private boolean helloSent;

    public ZitiVoiceClientSocket(ZitiSocketAddress server) {
        this.server = server;
    }

    @Override
    public void open() {
        Thread dial = new Thread(this::dial, "openziti-voice-dial");
        dial.setDaemon(true);
        dial.start();
    }

    private void dial() {
        AsynchronousSocketChannel ch = null;
        try {
            ZitiContext ctx = ZitiMc.context(server);
            ch = ctx.open();
            // Published before the connect, so close() can cancel a dial in flight; close() sets closed first, so
            // one of the two sees the other.
            channel.set(ch);
            if (closed) throw new IOException("closed");
            ch.connect(new ZitiAddress.Dial(server.getServiceName())).get(DIAL_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            in = new DataInputStream(new BufferedInputStream(Channels.newInputStream(ch)));
            out = Channels.newOutputStream(ch);
            if (closed) throw new IOException("closed");
            ModLog.LOG.info("Voice chat tunnel up over {} service '{}'", server.getNetwork().hostLabel,
                server.getServiceName());
            ready.complete(null);
        } catch (Exception | LinkageError t) {
            if (ch != null) closeChannel(ch);
            if (!closed) ModLog.LOG.warn("Voice chat tunnel to '{}' failed: {}", server.getServiceName(), t.toString());
            ready.completeExceptionally(t);
        }
    }

    @Override
    public RawUdpPacket read() throws Exception {
        try {
            ready.get();
        } catch (Exception e) {
            throw new IOException("voice chat tunnel not available: " + e.getMessage(), e);
        }
        byte[] data = VoiceTunnel.readFrame(in);
        framesIn.incrementAndGet();
        return new ZitiVoiceServerSocket.Packet(data, lastDestination);
    }

    /**
     * Sends down the tunnel whatever {@code address} is: Simple Voice Chat picks it from the game address or the
     * server's voice_host, and over OpenZiti or zrok neither is where voice goes.
     */
    @Override
    public void send(byte[] data, SocketAddress address) throws Exception {
        lastDestination = address;
        OutputStream o = out;
        if (o == null || closed) return;
        byte[] frame = VoiceTunnel.frame(data, 0, data.length);
        synchronized (writeLock) {
            if (!helloSent) {
                frame = VoiceTunnel.helloAnd(frame);
                helloSent = true;
            }
            o.write(frame);
            o.flush();
        }
    }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        AsynchronousSocketChannel ch = channel.get();
        if (ch != null) closeChannel(ch);
        ready.completeExceptionally(new IOException("closed"));
    }

    private static void closeChannel(AsynchronousSocketChannel ch) {
        try {
            ch.close();
        } catch (Exception | LinkageError ignored) {
            // closing anyway
        }
    }

    /**
     * Test hook: datagrams this socket received through its tunnel. Called by reflection from the compat harness
     * ({@code VoiceProbe}); nothing in the mod calls it.
     */
    public long framesIn() {
        return framesIn.get();
    }

    @Override
    public boolean isClosed() {
        return closed;
    }
}
