package org.openziti.minecraft.voice;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.ChannelInitializer;
import io.netty.channel.embedded.EmbeddedChannel;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.EOFException;
import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class VoiceDemuxTest {

    /** What Minecraft's child handler would see. */
    static final class GameSide extends ChannelInboundHandlerAdapter {
        final List<String> events = new ArrayList<>();
        final ByteBuf bytes = Unpooled.buffer();

        @Override
        public void channelActive(ChannelHandlerContext ctx) {
            events.add("active");
        }

        @Override
        public void channelRead(ChannelHandlerContext ctx, Object msg) {
            ByteBuf b = (ByteBuf) msg;
            if (bytes.readableBytes() == 0) events.add("read");
            bytes.writeBytes(b);
            b.release();
        }
    }

    private static EmbeddedChannel listener(GameSide game) {
        ChannelInitializer<Channel> mc = new ChannelInitializer<>() {
            @Override
            protected void initChannel(Channel ch) {
                ch.pipeline().addLast("game", game);
            }
        };
        return new EmbeddedChannel(VoiceDemux.wrap(mc));
    }

    @AfterEach
    void noSink() {
        VoiceHost.setSink(null);
    }

    @Test
    void minecraftConnectionReachesTheGameUnchanged() {
        GameSide game = new GameSide();
        EmbeddedChannel ch = listener(game);
        // Nothing is decided before the first byte: Minecraft has not seen the connection yet.
        assertTrue(game.events.isEmpty());
        byte[] handshake = {16, 0, (byte) 0xFF, 5, 9, 'l', 'o', 'c', 'a', 'l', 'h', 'o', 's', 't'};
        ch.writeInbound(Unpooled.wrappedBuffer(handshake, 0, 3));
        ch.writeInbound(Unpooled.wrappedBuffer(handshake, 3, handshake.length - 3));
        assertEquals(List.of("active", "read"), game.events);
        byte[] got = new byte[game.bytes.readableBytes()];
        game.bytes.readBytes(got);
        assertArrayEquals(handshake, got);
        assertNull(ch.pipeline().get("openziti_demux"));
        assertTrue(ch.isOpen());
    }

    @Test
    void legacyPingReachesTheGame() {
        GameSide game = new GameSide();
        EmbeddedChannel ch = listener(game);
        ch.writeInbound(Unpooled.wrappedBuffer(new byte[]{(byte) 0xFE, 1}));
        assertEquals(List.of("active", "read"), game.events);
    }

    @Test
    void voiceConnectionBecomesATunnelAndNeverReachesTheGame() {
        List<byte[]> received = new ArrayList<>();
        List<SocketAddress> from = new ArrayList<>();
        VoiceHost.setSink((data, address) -> {
            received.add(data);
            from.add(address);
        });
        GameSide game = new GameSide();
        EmbeddedChannel ch = listener(game);
        byte[] datagram = {1, 2, 3, 4};
        byte[] wire = VoiceTunnel.helloAnd(VoiceTunnel.frame(datagram, 0, datagram.length));
        // Split mid-hello and mid-frame.
        ch.writeInbound(Unpooled.wrappedBuffer(wire, 0, 2));
        ch.writeInbound(Unpooled.wrappedBuffer(wire, 2, 5));
        ch.writeInbound(Unpooled.wrappedBuffer(wire, 7, wire.length - 7));
        byte[] second = {9, 8};
        ch.writeInbound(Unpooled.wrappedBuffer(VoiceTunnel.frame(second, 0, 2)));

        assertTrue(game.events.isEmpty(), "Minecraft saw a voice connection: " + game.events);
        assertEquals(2, received.size());
        assertArrayEquals(datagram, received.get(0));
        assertArrayEquals(second, received.get(1));
        SocketAddress tunnel = from.get(0);
        assertEquals(tunnel, from.get(1));
        assertEquals(1, VoiceHost.tunnels());

        // The server's answer to that address goes back down the tunnel as a frame.
        assertTrue(VoiceHost.send(tunnel, new byte[]{7, 7, 7}));
        ByteBuf out = ch.readOutbound();
        byte[] framed = new byte[out.readableBytes()];
        out.readBytes(framed);
        out.release();
        assertArrayEquals(VoiceTunnel.frame(new byte[]{7, 7, 7}, 0, 3), framed);

        ch.close();
        assertEquals(0, VoiceHost.tunnels());
        // A closed tunnel's address is still known as one: the datagram is dropped, not sent as UDP.
        assertTrue(VoiceHost.send(tunnel, new byte[]{1}));
    }

    @Test
    void voiceWithoutSimpleVoiceChatIsClosed() {
        GameSide game = new GameSide();
        EmbeddedChannel ch = listener(game);
        ch.writeInbound(Unpooled.wrappedBuffer(VoiceTunnel.HELLO));
        assertFalse(ch.isOpen());
        assertTrue(game.events.isEmpty());
    }

    @Test
    void wrongHelloIsClosed() {
        VoiceHost.setSink((data, address) -> fail("no datagram expected"));
        GameSide game = new GameSide();
        EmbeddedChannel ch = listener(game);
        ch.writeInbound(Unpooled.wrappedBuffer(new byte[]{0, 'X', 'Y', 'Z', 1}));
        assertFalse(ch.isOpen());
        assertTrue(game.events.isEmpty());
    }

    @Test
    void oversizedFrameClosesTheTunnel() {
        VoiceHost.setSink((data, address) -> fail("no datagram expected"));
        EmbeddedChannel ch = listener(new GameSide());
        ch.writeInbound(Unpooled.wrappedBuffer(VoiceTunnel.HELLO));
        ch.writeInbound(Unpooled.wrappedBuffer(new byte[]{(byte) 0xFF, (byte) 0xFF, 0}));
        assertFalse(ch.isOpen());
    }

    @Test
    void sinkGoingAwayClosesTunnels() {
        VoiceHost.Sink sink = (data, address) -> {};
        VoiceHost.setSink(sink);
        EmbeddedChannel ch = listener(new GameSide());
        ch.writeInbound(Unpooled.wrappedBuffer(VoiceTunnel.HELLO));
        assertTrue(ch.isOpen());
        VoiceHost.clearSink((data, address) -> {});
        assertTrue(ch.isOpen(), "another sink must not clear this one");
        VoiceHost.clearSink(sink);
        ch.runPendingTasks();
        assertFalse(ch.isOpen());
    }

    @Test
    void ordinaryAddressesAreNotTunnels() {
        assertFalse(VoiceHost.send(new InetSocketAddress("127.0.0.1", 24454), new byte[]{1}));
    }

    @Test
    void framesRoundTrip() throws Exception {
        byte[] a = {1, 2, 3};
        byte[] b = new byte[VoiceTunnel.MAX_DATAGRAM];
        byte[] fa = VoiceTunnel.frame(a, 0, a.length);
        byte[] fb = VoiceTunnel.frame(b, 0, b.length);
        byte[] both = new byte[fa.length + fb.length];
        System.arraycopy(fa, 0, both, 0, fa.length);
        System.arraycopy(fb, 0, both, fa.length, fb.length);
        ByteArrayInputStream in = new ByteArrayInputStream(both);
        assertArrayEquals(a, VoiceTunnel.readFrame(in));
        assertArrayEquals(b, VoiceTunnel.readFrame(in));
        assertThrows(EOFException.class, () -> VoiceTunnel.readFrame(in));
        assertThrows(IllegalArgumentException.class, () -> VoiceTunnel.frame(new byte[VoiceTunnel.MAX_DATAGRAM + 1], 0,
            VoiceTunnel.MAX_DATAGRAM + 1));
    }

    /** A sink that says whether Simple Voice Chat holds a player at an address (null: it cannot tell). */
    private static final class FakeSink implements VoiceHost.Sink {
        volatile Boolean connected;
        long idle = VoiceHost.IDLE_MS;

        FakeSink(Boolean connected) {
            this.connected = connected;
        }

        @Override
        public void receive(byte[] data, SocketAddress from) {}

        @Override
        public Boolean playerConnected(SocketAddress address) {
            return connected;
        }

        @Override
        public long idleMs() {
            return idle;
        }
    }

    private static byte[] encryptedPacket() {
        byte[] p = new byte[40];
        p[0] = (byte) 0xFF;
        return p;
    }

    @Test
    void tunnelWithoutAConnectedPlayerExpires() {
        FakeSink sink = new FakeSink(false);
        VoiceHost.Tunnel t = new VoiceHost.Tunnel(VoiceHost.nextAddress(), new EmbeddedChannel(), sink);
        long start = t.opened;
        t.lastIn = start + VoiceHost.AUTH_DEADLINE_MS;
        assertNull(t.expired(start + 1000));
        assertNotNull(t.expired(start + VoiceHost.AUTH_DEADLINE_MS + 1), "no player connected");
        sink.connected = true;
        assertNull(t.expired(start + VoiceHost.AUTH_DEADLINE_MS + 1));
        assertTrue(t.confirmed);
    }

    @Test
    void pingRepliesDoNotKeepATunnelOpen() {
        // Simple Voice Chat answers pings without a secret: 24 bytes, which may start with 0xFF.
        FakeSink sink = new FakeSink(false);
        EmbeddedChannel ch = new EmbeddedChannel();
        VoiceHost.Tunnel t = new VoiceHost.Tunnel(VoiceHost.nextAddress(), ch, sink);
        byte[] ping = new byte[24];
        ping[0] = (byte) 0xFF;
        t.send(ping);
        t.send(encryptedPacket());
        t.lastIn = t.opened + VoiceHost.AUTH_DEADLINE_MS;
        assertNotNull(t.expired(t.opened + VoiceHost.AUTH_DEADLINE_MS + 1), "only Simple Voice Chat's word counts");
        releaseAll(ch);
    }

    @Test
    void encryptedReplyConfirmsWhenTheSinkCannotTell() {
        FakeSink sink = new FakeSink(null);
        EmbeddedChannel ch = new EmbeddedChannel();
        VoiceHost.Tunnel t = new VoiceHost.Tunnel(VoiceHost.nextAddress(), ch, sink);
        t.lastIn = t.opened + VoiceHost.AUTH_DEADLINE_MS;
        byte[] ping = new byte[24];
        ping[0] = (byte) 0xFF;
        t.send(ping);
        assertNotNull(t.expired(t.opened + VoiceHost.AUTH_DEADLINE_MS + 1), "a ping reply is no authentication");
        t.send(encryptedPacket());
        assertNull(t.expired(t.opened + VoiceHost.AUTH_DEADLINE_MS + 1));
        releaseAll(ch);
    }

    @Test
    void idleTunnelExpires() {
        VoiceHost.Tunnel t = new VoiceHost.Tunnel(VoiceHost.nextAddress(), new EmbeddedChannel(), new FakeSink(false));
        assertNull(t.expired(t.lastIn + VoiceHost.IDLE_MS));
        assertNotNull(t.expired(t.lastIn + VoiceHost.IDLE_MS + 1));
    }

    @Test
    void confirmedTunnelFollowsTheKeepAlive() {
        // keep_alive=60000: Simple Voice Chat keeps a silent player for ten intervals.
        FakeSink sink = new FakeSink(true);
        sink.idle = 600_000;
        VoiceHost.Tunnel t = new VoiceHost.Tunnel(VoiceHost.nextAddress(), new EmbeddedChannel(), sink);
        assertNull(t.expired(t.lastIn + 599_000));
        assertNotNull(t.expired(t.lastIn + 600_001));
    }

    @Test
    void confirmedTunnelClosesWhenItsPlayerIsGone() {
        FakeSink sink = new FakeSink(true);
        VoiceHost.Tunnel t = new VoiceHost.Tunnel(VoiceHost.nextAddress(), new EmbeddedChannel(), sink);
        assertNull(t.expired(t.lastIn + 1000));
        assertTrue(t.confirmed);
        sink.connected = null;
        assertNull(t.expired(t.lastIn + 1000), "unknown is not gone");
        sink.connected = false;
        assertNotNull(t.expired(t.lastIn + 1000), "player gone");
    }

    @Test
    void stalledWritesExpireAndPendingWritesAreBounded() {
        EmbeddedChannel ch = new EmbeddedChannel();
        VoiceHost.Tunnel t = new VoiceHost.Tunnel(VoiceHost.nextAddress(), ch, new FakeSink(true));
        long now = System.currentTimeMillis();
        t.lastIn = now;
        t.pending.set(VoiceHost.MAX_PENDING);
        t.stallSince = now;
        t.send(new byte[]{1});
        assertNull(ch.readOutbound(), "a full tunnel drops the datagram");
        assertEquals(VoiceHost.MAX_PENDING, t.pending.get());
        assertNull(t.expired(now + VoiceHost.WRITE_STALL_MS));
        assertNotNull(t.expired(now + VoiceHost.WRITE_STALL_MS + 1), "writes stalled");
        t.forceClose();
        assertFalse(ch.isOpen());
    }

    @Test
    void sendCompletesItsWrite() {
        EmbeddedChannel ch = new EmbeddedChannel();
        VoiceHost.Tunnel t = new VoiceHost.Tunnel(VoiceHost.nextAddress(), ch, new FakeSink(false));
        t.send(new byte[]{9});
        assertFalse(t.encryptedReply);
        assertEquals(0, t.pending.get());
        ByteBuf out = ch.readOutbound();
        assertEquals(3, out.readableBytes());
        out.release();
    }

    @Test
    void sinkChangeForceClosesTunnelsAndForgetsThem() {
        VoiceHost.setSink(new FakeSink(false));
        EmbeddedChannel ch = listener(new GameSide());
        ch.writeInbound(Unpooled.wrappedBuffer(VoiceTunnel.HELLO));
        assertEquals(1, VoiceHost.tunnels());
        VoiceHost.setSink(new FakeSink(false));
        assertFalse(ch.isOpen());
        assertEquals(0, VoiceHost.tunnels());
    }

    private static void releaseAll(EmbeddedChannel ch) {
        for (Object o; (o = ch.readOutbound()) != null; ) ((ByteBuf) o).release();
    }
}
