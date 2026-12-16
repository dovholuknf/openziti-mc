package org.openziti.minecraft.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import io.netty.bootstrap.AbstractBootstrap;
import io.netty.bootstrap.Bootstrap;
import io.netty.channel.ChannelFuture;
import io.netty.channel.ChannelPromise;
import net.minecraft.network.Connection;
import org.openziti.ZitiAddress;
import org.openziti.ZitiContext;
import org.openziti.minecraft.DialRefusedException;
import org.openziti.minecraft.ZitiMc;
import org.openziti.minecraft.address.ZitiSocketAddress;
import org.openziti.minecraft.net.CloseQuiet;
import org.openziti.minecraft.net.Network;
import org.openziti.minecraft.net.DialPlan;
import org.openziti.minecraft.net.DialScope;
import org.openziti.minecraft.net.ConnectionInfo;
import org.openziti.minecraft.voice.VoiceAddress;
import org.openziti.netty.ZitiChannelFactory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.net.ConnectException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Substitutes Netty's NIO/Epoll socket channel and TCP connect with a Ziti channel and
 * a {@link ZitiAddress.Dial} when the destination is a {@link ZitiSocketAddress}.
 *
 * <p>Flow: {@link ServerNameResolverMixin} returns a {@code ZitiSocketAddress} for a
 * Ziti service name. {@link Connection#connect} receives it. We tag the call in
 * {@link DialScope}, then redirect the two Netty bootstrap calls that build the channel and
 * initiate the connect.
 *
 * <p>Targets are selected by name so one source fits every version: the Netty calls live in the static
 * {@code connect(InetSocketAddress, boolean, Connection)} from 1.20.1 through 1.21.11, in
 * {@code connect(InetSocketAddress, EventLoopGroupHolder, Connection)} on 26.x, and inline in
 * {@code connectToServer} on 1.20. The address is read with MixinExtras {@code @Local(argsOnly = true)} because
 * the other parameters differ between versions.
 */
@Mixin(Connection.class)
public abstract class ConnectionMixin {

    @Inject(
        method = {"connect", "connectToServer"},
        at = @At("HEAD")
    )
    private static void zitimc$captureZitiAddress(
            CallbackInfoReturnable<?> cir,
            @Local(argsOnly = true) InetSocketAddress address) {
        if (address instanceof ZitiSocketAddress zsa) {
            // From 1.20.1 connectToServer calls connect, and both are hooked: the inner call is the same dial.
            if (DialScope.service() == zsa) return;
            DialScope.begin(zsa);
            ZitiMc.LOG.info("Dialing {} service {}", zsa.getNetwork().hostLabel, zsa.getServiceName());
            // Before the channel factory below captures the context: a new zrok access may replace it.
            try {
                if (zsa.getRefusal() != null) throw new DialRefusedException(zsa.getRefusal(), zsa.getRefusal());
                ZitiMc.prepareDial(zsa);
            } catch (DialRefusedException e) {
                // zrok refused the access, or a ping skipped it: the server list shows the short reason.
                zitimc$notePing(e.shortReason());
                DialScope.end();
                throw e;
            }
        } else {
            DialScope.begin(null);
        }
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    @Redirect(
        method = {"connect", "connectToServer"},
        at = @At(
            value = "INVOKE",
            target = "Lio/netty/bootstrap/Bootstrap;channel(Ljava/lang/Class;)Lio/netty/bootstrap/AbstractBootstrap;",
            remap = false
        )
    )
    private static AbstractBootstrap zitimc$swapChannelFactory(
            Bootstrap bootstrap,
            Class channelClass) {
        ZitiSocketAddress service = DialScope.service();
        if (service == null) {
            return bootstrap.channel(channelClass);
        }
        ZitiContext ctx = ZitiMc.leaseContext(service);
        ZitiMc.release(DialScope.lease(ctx));
        return bootstrap.channelFactory(new ZitiChannelFactory(ctx));
    }

    @Redirect(
        method = {"connect", "connectToServer"},
        at = @At(
            value = "INVOKE",
            target = "Lio/netty/bootstrap/Bootstrap;connect(Ljava/net/InetAddress;I)Lio/netty/channel/ChannelFuture;",
            remap = false
        )
    )
    private static ChannelFuture zitimc$swapConnect(
            Bootstrap bootstrap,
            InetAddress address,
            int port) {
        ZitiSocketAddress service = DialScope.service();
        ZitiContext ctx = DialScope.takeContext();
        try {
            if (service == null || ctx == null) {
                ZitiMc.release(ctx);
                return bootstrap.connect(address, port);
            }
            ChannelFuture connect;
            try {
                zitimc$waitForServiceCatalog(ctx, service);
                connect = bootstrap.connect(new ZitiAddress.Dial(service.getServiceName()));
                connect.channel().pipeline().addFirst(new CloseQuiet());
                ConnectionInfo.clientDial(service, connect.channel());
                // Before Minecraft's channelActive reads it, and again once connected: Simple Voice Chat needs an
                // InetSocketAddress here, and the mod's voice socket reads the service from it.
                VoiceAddress.mark(connect.channel(), service);
                ChannelFuture marked = connect;
                connect.addListener(f -> VoiceAddress.mark(marked.channel(), service));
            } catch (RuntimeException | Error e) {
                ZitiMc.release(ctx);
                throw e;
            }
            connect.channel().closeFuture().addListener(f -> ZitiMc.release(ctx));
            return zitimc$plainFailure(connect, DialPlan.pingNotes(), service);
        } finally {
            DialScope.begin(null);
        }
    }

    /**
     * Minecraft shows a failed connect's exception message as is. The SDK's "service ... has
     * no terminators" means nobody is hosting the service right now, so say that instead.
     * The SDK error is logged, not set as the cause: vanilla's ConnectScreen shows the cause's
     * message when there is one, which put the raw service id back on the screen.
     */
    @Unique
    private static ChannelFuture zitimc$plainFailure(ChannelFuture connect, Consumer<String> pingNotes,
                                                    ZitiSocketAddress service) {
        ChannelPromise promise = connect.channel().newPromise();
        connect.addListener(f -> {
            if (f.isSuccess()) {
                promise.setSuccess();
                return;
            }
            Throwable cause = f.cause();
            String msg = cause == null ? null : cause.getMessage();
            if (msg != null && msg.contains("has no terminators")) {
                ZitiMc.LOG.info("{} ({})", NOBODY_HOSTING, msg);
                // Before the failure: the ping thread reads the note once the connect fails.
                if (pingNotes != null) pingNotes.accept(NOBODY_HOSTING_SHORT);
                promise.setFailure(new ConnectException(NOBODY_HOSTING));
            } else {
                // A refused access (a zrok limit, say) is why the dial fails; the SDK's own message says nothing.
                String refused = service.getNetwork() == Network.ZROK
                    ? ZitiMc.zrokAccessFailure(service.getServiceName()) : null;
                if (refused != null) {
                    ZitiMc.LOG.info("{} ({})", refused, msg);
                    promise.setFailure(new ConnectException(refused));
                } else {
                    promise.setFailure(cause);
                }
            }
        });
        return promise;
    }

    @Unique
    private static final String NOBODY_HOSTING = "Nobody is hosting this server right now.";

    @Unique
    private static final String NOBODY_HOSTING_SHORT = "Nobody is hosting right now.";

    /** Tells a server-list ping on this thread why it failed; nothing for a join. */
    @Unique
    private static void zitimc$notePing(String why) {
        Consumer<String> notes = DialPlan.pingNotes();
        if (notes != null && why != null) notes.accept(why);
    }

    /**
     * Blocks until the requested service appears in the SDK's catalog or a deadline
     * expires. Uses the SDK's own blocking {@code getService(name, timeoutMillis)} so
     * we wait on actual catalog state rather than wall-clock polling.
     *
     * <p>No retry loop on the dial itself. MC's {@code Connection} handler is
     * {@code @Sharable(false)}, so retrying the {@code Bootstrap.connect} fails on the
     * second attempt with a pipeline exception regardless of the underlying SDK state.
     * Far better to make the first attempt succeed by ensuring the catalog is ready.
     */
    @Unique
    private static void zitimc$waitForServiceCatalog(ZitiContext ctx, ZitiSocketAddress address) {
        String service = address.getServiceName();
        try {
            Object detail = ctx.getService(service, org.openziti.minecraft.Timeouts.DIAL.toMillis());
            if (detail == null) {
                ZitiMc.LOG.warn("Ziti service '{}' did not appear in the catalog within {}s; dialing anyway", service,
                    org.openziti.minecraft.Timeouts.DIAL.toSeconds());
            }
        } catch (Exception | LinkageError t) {
            ZitiMc.LOG.warn("Ziti service '{}' lookup failed; dialing anyway: {}", service, t.getMessage());
        }
    }
}
