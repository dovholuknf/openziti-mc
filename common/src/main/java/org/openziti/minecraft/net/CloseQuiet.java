package org.openziti.minecraft.net;

import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelPromise;
import org.openziti.minecraft.ModLog;

import java.nio.channels.AsynchronousCloseException;
import java.nio.channels.ClosedChannelException;

/**
 * First in the pipeline of a Ziti channel. Closing the channel (a disconnect, Reconnect, or stopping a host) makes the
 * SDK's pending read or begin-read fail with a close exception, and Netty then logs it at WARN as having reached the
 * tail of the pipeline. When the channel is already closed the exception only says so: it is logged at DEBUG and
 * stops here. Any other exception, and a close exception on a channel that is still active, goes on as before.
 */
public final class CloseQuiet extends ChannelDuplexHandler {

    /** Set when close() passes through: the SDK fails its pending read inside the close, while isActive() is still true. */
    private volatile boolean closing;

    @Override
    public void close(ChannelHandlerContext ctx, ChannelPromise promise) throws Exception {
        closing = true;
        super.close(ctx, promise);
    }

    @Override
    public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) {
        if ((closing || !ctx.channel().isActive()) && isCloseException(cause)) {
            ModLog.LOG.debug("Ignoring {} on a channel that is closed", cause.getClass().getSimpleName());
            return;
        }
        ctx.fireExceptionCaught(cause);
    }

    private static boolean isCloseException(Throwable t) {
        for (int i = 0; t != null && i < 5; i++, t = t.getCause()) {
            if (t instanceof AsynchronousCloseException || t instanceof ClosedChannelException) return true;
        }
        return false;
    }
}
