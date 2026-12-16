package org.openziti.minecraft.voice;

import org.openziti.minecraft.ModLog;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.ChannelInitializer;
import io.netty.handler.codec.ByteToMessageDecoder;
import io.netty.util.ReferenceCountUtil;
import io.netty.util.concurrent.ScheduledFuture;

import java.net.SocketAddress;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * First handler on every connection the hosted Ziti service accepts. It holds back channelActive and the first
 * bytes until it can tell a voice connection ({@link VoiceTunnel#HELLO}) from a Minecraft one. A Minecraft one gets
 * Minecraft's own child handler, then the held events, so the game sees an ordinary new connection. A voice one
 * never reaches Minecraft: it becomes a tunnel to Simple Voice Chat ({@link VoiceHost}).
 */
public final class VoiceDemux extends ChannelInboundHandlerAdapter {

    /** A connection that sends nothing for this long is closed. Minecraft would close it after 30 s too. */
    private static final long UNDECIDED_TIMEOUT_SECONDS = org.openziti.minecraft.Timeouts.UNDECIDED_CONNECTION.toSeconds();

    private final ChannelHandler gameHandler;
    private ByteBuf held;
    private boolean activeHeld;
    private ScheduledFuture<?> timeout;

    private VoiceDemux(ChannelHandler gameHandler) {
        this.gameHandler = gameHandler;
    }

    /** Wraps Minecraft's child handler for the Ziti listener. */
    public static ChannelHandler wrap(ChannelHandler gameHandler) {
        return new ChannelInitializer<Channel>() {
            @Override
            protected void initChannel(Channel ch) {
                ch.pipeline().addLast("openziti_demux", new VoiceDemux(gameHandler));
            }
        };
    }

    @Override
    public void handlerAdded(ChannelHandlerContext ctx) {
        held = ctx.alloc().buffer(VoiceTunnel.HELLO.length);
        timeout = ctx.executor().schedule(() -> {
            ModLog.LOG.info("Closing a Ziti connection that sent nothing in {}s", UNDECIDED_TIMEOUT_SECONDS);
            ctx.close();
        }, UNDECIDED_TIMEOUT_SECONDS, TimeUnit.SECONDS);
    }

    @Override
    public void channelActive(ChannelHandlerContext ctx) {
        activeHeld = true;
        // Read on even if auto-read is off: nothing past this handler has asked yet.
        ctx.read();
    }

    @Override
    public void channelRead(ChannelHandlerContext ctx, Object msg) {
        if (!(msg instanceof ByteBuf in)) {
            ctx.fireChannelRead(msg);
            return;
        }
        held.writeBytes(in);
        in.release();
        if (held.readableBytes() == 0) {
            ctx.read();
            return;
        }
        if (!VoiceTunnel.isVoice(held.getByte(held.readerIndex()))) {
            toGame(ctx);
            return;
        }
        if (held.readableBytes() < VoiceTunnel.HELLO.length) {
            ctx.read();
            return;
        }
        byte[] head = new byte[VoiceTunnel.HELLO.length];
        held.readBytes(head);
        if (!VoiceTunnel.isHello(head)) {
            ModLog.LOG.info("Closing a Ziti connection with an unknown first message");
            ctx.close();
            return;
        }
        toVoice(ctx);
    }

    @Override
    public void channelReadComplete(ChannelHandlerContext ctx) {
        // Held back with the reads until the connection is decided.
    }

    @Override
    public void channelInactive(ChannelHandlerContext ctx) {
        cancelTimeout();
        if (activeHeld) {
            // Never decided: Minecraft never saw it, so it must not see it end.
            return;
        }
        ctx.fireChannelInactive();
    }

    @Override
    public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) {
        if (activeHeld) {
            ModLog.LOG.info("Closing an undecided Ziti connection: {}", cause.toString());
            ctx.close();
            return;
        }
        ctx.fireExceptionCaught(cause);
    }

    @Override
    public void handlerRemoved(ChannelHandlerContext ctx) {
        cancelTimeout();
        if (held != null) {
            ReferenceCountUtil.safeRelease(held);
            held = null;
        }
    }

    /** Hands the connection to Minecraft as if this handler had never been there. */
    private void toGame(ChannelHandlerContext ctx) {
        cancelTimeout();
        ByteBuf bytes = held;
        held = null;
        ctx.pipeline().addAfter(ctx.name(), null, gameHandler);
        if (activeHeld) {
            activeHeld = false;
            ctx.fireChannelActive();
        }
        ctx.pipeline().remove(this);
        ctx.fireChannelRead(bytes);
        ctx.fireChannelReadComplete();
    }

    private void toVoice(ChannelHandlerContext ctx) {
        cancelTimeout();
        activeHeld = false;
        Channel ch = ctx.channel();
        SocketAddress address = VoiceHost.open(ch);
        if (address == null) {
            ModLog.LOG.info("Closing a voice connection: Simple Voice Chat is not running on this host");
            ctx.close();
            return;
        }
        ModLog.LOG.info("Voice tunnel {} opened", address);
        ByteBuf rest = held;
        held = null;
        ctx.pipeline().addAfter(ctx.name(), "openziti_voice_frames", new FrameDecoder());
        ctx.pipeline().addAfter("openziti_voice_frames", "openziti_voice", new TunnelHandler(address));
        ctx.pipeline().remove(this);
        ch.config().setAutoRead(true);
        if (rest.isReadable()) {
            ctx.fireChannelRead(rest);
        } else {
            rest.release();
        }
        ctx.fireChannelReadComplete();
    }

    private void cancelTimeout() {
        if (timeout != null) {
            timeout.cancel(false);
            timeout = null;
        }
    }

    /** Splits the stream into datagrams. */
    static final class FrameDecoder extends ByteToMessageDecoder {
        @Override
        protected void decode(ChannelHandlerContext ctx, ByteBuf in, List<Object> out) throws Exception {
            while (in.readableBytes() >= 2) {
                int length = in.getUnsignedShort(in.readerIndex());
                if (length > VoiceTunnel.MAX_DATAGRAM) {
                    throw new java.io.IOException("voice frame of " + length + " bytes");
                }
                if (in.readableBytes() < 2 + length) return;
                in.skipBytes(2);
                byte[] data = new byte[length];
                in.readBytes(data);
                out.add(Unpooled.wrappedBuffer(data));
            }
        }
    }

    /** Passes each datagram to Simple Voice Chat as coming from this tunnel's address. */
    static final class TunnelHandler extends ChannelInboundHandlerAdapter {
        private final SocketAddress address;

        TunnelHandler(SocketAddress address) {
            this.address = address;
        }

        @Override
        public void channelRead(ChannelHandlerContext ctx, Object msg) {
            ByteBuf buf = (ByteBuf) msg;
            try {
                byte[] data = new byte[buf.readableBytes()];
                buf.readBytes(data);
                VoiceHost.receive(address, data);
            } finally {
                buf.release();
            }
        }

        @Override
        public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) {
            ModLog.LOG.info("Voice tunnel {} failed: {}", address, cause.toString());
            ctx.close();
        }
    }
}
