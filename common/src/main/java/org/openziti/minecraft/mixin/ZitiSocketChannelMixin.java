package org.openziti.minecraft.mixin;

import org.openziti.minecraft.ZitiMc;
import org.openziti.net.Message;
import org.openziti.net.ZitiProtocol;
import org.openziti.net.ZitiSocketChannel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.nio.channels.AsynchronousSocketChannel;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Keeps the data a peer sent before it closed the connection.
 *
 * <p>The Ziti SDK (0.28.x and 0.36.x alike) handles a StateClosed from the far side by ending the receive queue
 * and then calling {@code close()}, which cancels the queue: whatever was received but not read yet is thrown
 * away, and reads fail. Netty's {@code ZitiChannel} re-arms its read on the event loop after each batch, so data,
 * FIN and StateClosed that arrive close together (a fast or local router) lose the last packets. That is the
 * server's login-disconnect packet when it refuses a join ("Incompatible client!"), and the player saw only
 * "Disconnected".
 *
 * <p>Here a remote StateClosed only ends the queue, so reads drain what is buffered and then see end of stream,
 * as with a FIN, and the reader closes the channel. A timer closes it anyway after {@link #GRACE_SECONDS}, for a
 * reader that never comes back.
 */
@Mixin(value = ZitiSocketChannel.class, remap = false)
public abstract class ZitiSocketChannelMixin {

    private static final long GRACE_SECONDS = 10;

    private static final ScheduledExecutorService ZITIMC$CLOSER = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "ziti-remote-close");
        t.setDaemon(true);
        return t;
    });

    /**
     * Kotlin types are not on the compile classpath (the SDK brings them at run time), so the receive queue's
     * {@code close(Throwable)} and {@code Unit.INSTANCE} are reached by handle.
     */
    private static final MethodHandle ZITIMC$CLOSE_QUEUE;
    private static final Object ZITIMC$UNIT;

    static {
        try {
            MethodHandles.Lookup lookup = MethodHandles.publicLookup();
            ClassLoader loader = ZitiSocketChannel.class.getClassLoader();
            Class<?> sendChannel = Class.forName("kotlinx.coroutines.channels.SendChannel", false, loader);
            Class<?> channel = Class.forName("kotlinx.coroutines.channels.Channel", false, loader);
            MethodHandle getQueue = lookup.findVirtual(ZitiSocketChannel.class, "getReceiveQueue",
                MethodType.methodType(channel));
            MethodHandle close = lookup.findVirtual(sendChannel, "close",
                MethodType.methodType(boolean.class, Throwable.class));
            ZITIMC$CLOSE_QUEUE = MethodHandles.filterArguments(
                close.asType(MethodType.methodType(boolean.class, channel, Throwable.class)), 0, getQueue);
            ZITIMC$UNIT = Class.forName("kotlin.Unit", false, loader).getField("INSTANCE").get(null);
        } catch (ReflectiveOperationException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    @Shadow
    private void deregister() {
    }

    /** {@code msg} is null when the suspended function resumes, so this acts only on a message's first entry. */
    @Inject(method = "receiveMsg", at = @At("HEAD"), cancellable = true)
    private void zitimc$drainBeforeClose(Message msg, @Coerce Object cont,
                                         CallbackInfoReturnable<Object> cir) {
        if (msg == null || msg.getContent() != ZitiProtocol.ContentType.StateClosed) {
            return;
        }
        AsynchronousSocketChannel self = (AsynchronousSocketChannel) (Object) this;
        try {
            boolean ignored = (boolean) ZITIMC$CLOSE_QUEUE.invoke(self, (Throwable) null);
        } catch (Throwable t) {
            ZitiMc.LOG.warn("Could not end a closed Ziti connection's input; closing it now", t);
            return;
        }
        deregister();
        ZITIMC$CLOSER.schedule(() -> {
            if (self.isOpen()) {
                ZitiMc.LOG.debug("Closing a Ziti connection the peer closed {}s ago", GRACE_SECONDS);
                try {
                    self.close();
                } catch (java.io.IOException ignored) {
                }
            }
        }, GRACE_SECONDS, TimeUnit.SECONDS);
        cir.setReturnValue(ZITIMC$UNIT);
    }
}
