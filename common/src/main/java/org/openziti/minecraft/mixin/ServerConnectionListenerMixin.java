package org.openziti.minecraft.mixin;

import io.netty.bootstrap.ServerBootstrap;
import io.netty.channel.ChannelFuture;
import io.netty.channel.ChannelHandler;
import io.netty.channel.EventLoopGroup;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerConnectionListener;
import org.openziti.minecraft.ZitiMc;
import org.openziti.minecraft.net.ZitiListener;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.io.IOException;

/**
 * Hooks the dedicated/integrated server's TCP listener and, when the mod is enabled,
 * binds on a Ziti service instead.
 *
 * <p>The same method runs for both a dedicated server (always) and a client's
 * integrated server when the player clicks Open to LAN. Either way we capture the
 * {@link EventLoopGroup} and child {@link ChannelHandler} that vanilla passes to its
 * {@link ServerBootstrap}, then replace vanilla's {@code bind()} with a second
 * {@link ServerBootstrap} that uses {@code ZitiServerChannelFactory} and binds to a
 * {@code ZitiAddress.Bind}. Vanilla adds the returned {@link ChannelFuture} to its own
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
     * Binds the Ziti listener in place of vanilla's TCP bind; see {@link ZitiListener#bind}.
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
        return ZitiListener.bind(this.server, tcp, childHandler, group);
    }

    @Inject(method = "stop", at = @At("HEAD"))
    private void zitimc$listenerStopped(CallbackInfo ci) {
        ZitiMc.listenerStopped();
    }
}
