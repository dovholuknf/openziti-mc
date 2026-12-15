package org.openziti.minecraft.mixin;

import io.netty.bootstrap.ServerBootstrap;
import io.netty.channel.ChannelFuture;
import io.netty.channel.ChannelHandler;
import io.netty.channel.EventLoopGroup;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerConnectionListener;
import org.openziti.ZitiAddress;
import org.openziti.ZitiContext;
import org.openziti.minecraft.ZitiMc;
import org.openziti.minecraft.net.ConnectionInfo;
import org.openziti.minecraft.net.ListenerChildren;
import org.openziti.minecraft.net.Network;
import org.openziti.net.ZitiServerSocketChannel;
import org.openziti.netty.ZitiServerChannel;
import org.openziti.minecraft.voice.VoiceDemux;
import org.openziti.netty.ZitiServerChannelFactory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.io.IOException;
import java.util.concurrent.TimeUnit;

/**
 * Hooks the dedicated/integrated server's TCP listener and, when the mod is enabled,
 * binds on a Ziti service instead.
 *
 * <p>The same method runs for both a dedicated server (always) and a client's
 * integrated server when the player clicks Open to LAN. Either way we capture the
 * {@link EventLoopGroup} and child {@link ChannelHandler} that vanilla passes to its
 * {@link ServerBootstrap}, then replace vanilla's {@code bind()} with a second
 * {@link ServerBootstrap} that uses {@link ZitiServerChannelFactory} and binds to a
 * {@link ZitiAddress.Bind}. Vanilla adds the returned {@link ChannelFuture} to its own
 * {@code channels} list, so {@link ServerConnectionListener#stop()} closes it for us.
 * The TCP bootstrap is never bound, so the server is reachable on the overlay only,
 * at no moment on a TCP port -- zero-trust posture.
 */
@Mixin(ServerConnectionListener.class)
public abstract class ServerConnectionListenerMixin {

    @Shadow
    @org.spongepowered.asm.mixin.Final
    MinecraftServer server;

    @Unique
    private ChannelHandler zitimc$childHandler;

    @Unique
    private EventLoopGroup zitimc$group;

    @ModifyArg(
        method = "startTcpServerListener",
        at = @At(
            value = "INVOKE",
            target = "Lio/netty/bootstrap/ServerBootstrap;childHandler(Lio/netty/channel/ChannelHandler;)Lio/netty/bootstrap/ServerBootstrap;",
            remap = false
        )
    )
    private ChannelHandler zitimc$captureChildHandler(ChannelHandler childHandler) {
        this.zitimc$childHandler = childHandler;
        return childHandler;
    }

    @ModifyArg(
        method = "startTcpServerListener",
        at = @At(
            value = "INVOKE",
            target = "Lio/netty/bootstrap/ServerBootstrap;group(Lio/netty/channel/EventLoopGroup;)Lio/netty/bootstrap/ServerBootstrap;",
            remap = false
        )
    )
    private EventLoopGroup zitimc$captureGroup(EventLoopGroup group) {
        this.zitimc$group = group;
        return group;
    }

    /**
     * Binds the Ziti listener in place of vanilla's TCP bind. Fails closed: if the Ziti
     * listener cannot bind, nothing is listening and the IOException reaches vanilla, which
     * stops a dedicated server or fails Open to LAN. On Open to LAN the wait for a router to
     * accept the bind comes after, off the render thread; if no router accepts, the listener is
     * closed and the player is told.
     */
    @Redirect(
        method = "startTcpServerListener",
        at = @At(
            value = "INVOKE",
            target = "Lio/netty/bootstrap/ServerBootstrap;bind()Lio/netty/channel/ChannelFuture;",
            remap = false
        ),
        require = 1
    )
    private ChannelFuture zitimc$bindZitiListener(ServerBootstrap tcp) throws IOException {
        ChannelHandler childHandler = this.zitimc$childHandler;
        EventLoopGroup group = this.zitimc$group;
        // Don't keep references around after server start.
        this.zitimc$childHandler = null;
        this.zitimc$group = null;
        ZitiMc.HostPlan plan = ZitiMc.hostPlan(this.server.isDedicatedServer());
        Network network = plan.network();
        // Every publish supersedes the last overlay listener, a plain TCP one too: a router answer still
        // pending for it must not unpublish this world, nor its share or join line show for it. Before
        // setHosting, which this clears.
        if (network == Network.INTERNET) ZitiMc.listenerStopped();
        long attempt = network == Network.INTERNET ? 0 : ZitiMc.listenerStarting();
        // Before e4mc's code at the TAIL of this method, which checks it.
        ZitiMc.setHosting(network);
        // Each listener closes its own connections when it closes (a failed start, Stop Hosting), even those
        // that have not reached the player list yet.
        if (network == Network.INTERNET) {
            if (childHandler == null) return tcp.bind();
            ListenerChildren children = new ListenerChildren(childHandler);
            tcp.childHandler(children);
            ChannelFuture tcpFuture = tcp.bind();
            children.closeWith(tcpFuture.channel());
            return tcpFuture;
        }
        try {
            if (childHandler == null || group == null) {
                throw new IOException("Failed to capture child handler or event group; cannot bind Ziti listener");
            }
            String service = ZitiMc.hostServiceName(plan);
            if (service == null || service.isEmpty()) {
                throw new IOException("OpenZiti server is enabled but serviceName is empty");
            }

            ZitiMc.LOG.info("Binding Minecraft server to {} service '{}' (no TCP listener)", network.hostLabel, service);
            // No TCP listener: Simple Voice Chat's UDP socket takes loopback (the host's own player) only, while
            // ZitiMc.hostingOnOverlay() (set above) says so.
            ZitiContext ctx = ZitiMc.hostContext(network);
            // Open to LAN runs here on the render thread: a context that is not Active (the controller is not
            // answering) must not be bound on, which would hold the game for seconds. The screen's warm-up has
            // already waited for it off-thread.
            if (!this.server.isDedicatedServer() && !(ctx.getStatus() instanceof ZitiContext.Status.Active)) {
                throw new IOException("cannot reach the " + network.hostLabel + " controller (status " + ctx.getStatus()
                    + "). Check the identity and the network");
            }
            ServerBootstrap bootstrap = new ServerBootstrap();
            bootstrap.channelFactory(new ZitiServerChannelFactory(ctx));
            // Voice chat tunnels arrive on the same service; the demux keeps them away from Minecraft.
            ListenerChildren children = new ListenerChildren(VoiceDemux.wrap(childHandler));
            bootstrap.childHandler(children);
            bootstrap.group(group);
            ChannelFuture zitiFuture = bootstrap.bind(new ZitiAddress.Bind(service)).syncUninterruptibly();
            children.closeWith(zitiFuture.channel());
            ConnectionInfo.hosted(network, service, zitiFuture.channel());
            // Not logged: for a closed zrok share it names friends' emails, and players post this log.
            String howToJoin = ZitiMc.howToJoin(network, service);
            if (this.server.isDedicatedServer()) {
                zitimc$awaitRouterBind(zitiFuture, service);
                ZitiMc.LOG.info("Ziti listener bound on service '{}'", service);
                ZitiMc.setHostedHowToJoin(howToJoin);
                // A dedicated server runs this before its player list exists; queue the line on the
                // server thread for anyone already there.
                MinecraftServer mcServer = this.server;
                mcServer.execute(() -> {
                    if (mcServer.getPlayerList() == null) return;
                    mcServer.getPlayerList().broadcastSystemMessage(Component.literal(howToJoin), false);
                });
            } else {
                // Open to LAN runs this on the render thread, and a router can take up to 45 s to accept
                // the bind: wait on a thread of its own. The publish message says the world is opening
                // (PublishCommandMixin); a second line says how friends join once a router holds the bind.
                ZitiMc.setHostedHowToJoin(network.hostLabel + ": opening '" + service
                    + "' to friends. A line here says when they can join.");
                MinecraftServer mcServer = this.server;
                // Closed if vanilla refuses the publish after this bind (ZitiMc.publishReturned).
                ZitiMc.publishBound(attempt, () -> zitiFuture.channel().close());
                // Both outcomes are handled on the client thread once vanilla's publish has returned (the
                // screen publishes there, /publish on the server thread), only if it published, and only
                // for this listener.
                Thread waiter = new Thread(() -> {
                    try {
                        zitimc$awaitRouterBind(zitiFuture, service);
                        ZitiMc.afterPublish(attempt, () -> {
                            if (!mcServer.isRunning() || !zitiFuture.channel().isOpen()) {
                                // The world closed while a router was answering: nothing to announce.
                                zitiFuture.channel().close();
                                return;
                            }
                            ZitiMc.LOG.info("Ziti listener bound on service '{}'", service);
                            ZitiMc.setHostedHowToJoin(howToJoin);
                            ZitiMc.reportHostReady(howToJoin);
                        }, () -> zitiFuture.channel().close());
                    } catch (IOException e) {
                        zitiFuture.channel().close();
                        ZitiMc.afterPublish(attempt, () -> {
                            if (!mcServer.isRunning()) {
                                ZitiMc.LOG.info("Ziti listener on '{}' stopped with its world: {}", service, e.getMessage());
                                return;
                            }
                            ZitiMc.LOG.error("Ziti listener on '{}' failed; nothing is listening: {}", service, e.getMessage());
                            // Vanilla marked the world published; undo that, so the player can open it again.
                            ZitiMc.listenerStopped();
                            if (!ZitiMc.unpublish(mcServer)) return;
                            ZitiMc.reportHostError(network.hostLabel + " hosting failed: " + e.getMessage()
                                + ". Open the world to friends again to retry.");
                        }, () -> ZitiMc.LOG.info("Ziti listener on '{}' stopped with its world: {}", service, e.getMessage()));
                    }
                }, "ziti-router-bind");
                waiter.setDaemon(true);
                waiter.start();
            }
            return zitiFuture;
        } catch (Throwable t) {
            ZitiMc.LOG.error("Failed to bind Ziti listener; nothing is listening", t);
            if (!this.server.isDedicatedServer()) {
                Throwable why = t.getCause() != null && t.getMessage() != null && t.getMessage().startsWith("java.")
                    ? t.getCause() : t;
                String problem = ZitiMc.warmupProblem();
                String reason = problem != null
                    ? "cannot reach the " + network.hostLabel + " controller (status " + problem + "). Check the identity and the network"
                    : why.getMessage();
                ZitiMc.reportHostError(network.hostLabel + " hosting failed: " + reason);
            }
            // Clears the hosted-share state after a failed bind and lets go of the context.
            ZitiMc.listenerStopped();
            throw t instanceof IOException io ? io : new IOException("Failed to bind Ziti listener: " + t, t);
        }
    }

    /**
     * A finished Netty bind only means the SDK started binding: routers accept or refuse the
     * bind afterwards. Waits until at least one router holds the bind, so the share is never
     * announced while friends cannot reach it. Both SDKs (0.28.1 and the patched 0.36.0) report
     * this as the server channel's state; the enum constant is {@code bound} in one and
     * {@code Bound} in the other.
     */
    @Unique
    private static void zitimc$awaitRouterBind(ChannelFuture future, String service) throws IOException {
        if (!(future.channel() instanceof ZitiServerChannel zsc)
                || !(zsc.getCh() instanceof ZitiServerSocketChannel ssc)) {
            future.channel().close();
            throw new IOException("Ziti listener for '" + service + "' is not a Ziti server channel");
        }
        long deadline = System.nanoTime() + ROUTER_BIND_TIMEOUT_NANOS;
        while (true) {
            String state = ssc.getState().name();
            if (state.equalsIgnoreCase("bound")) return;
            if (state.equalsIgnoreCase("closed") || !future.channel().isOpen()) {
                throw new IOException("No OpenZiti router accepted the bind on '" + service + "'");
            }
            if (System.nanoTime() >= deadline) {
                future.channel().close();
                throw new IOException("No OpenZiti router accepted the bind on '" + service + "' within "
                    + TimeUnit.NANOSECONDS.toSeconds(ROUTER_BIND_TIMEOUT_NANOS) + "s");
            }
            try {
                Thread.sleep(50);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                future.channel().close();
                throw new IOException("Interrupted while waiting for a router to accept the bind on '" + service + "'");
            }
        }
    }

    /**
     * The patched SDK waits 3 s to pick routers by latency and gives a router 10 s to answer
     * BIND, and the first encrypted bind may still be loading libsodium (see ZitiMc.init).
     */
    @Unique
    private static final long ROUTER_BIND_TIMEOUT_NANOS = TimeUnit.SECONDS.toNanos(45);

    @Inject(method = "stop", at = @At("HEAD"))
    private void zitimc$listenerStopped(CallbackInfo ci) {
        ZitiMc.listenerStopped();
    }
}
