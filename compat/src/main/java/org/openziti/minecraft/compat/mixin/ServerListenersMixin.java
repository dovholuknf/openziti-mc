package org.openziti.minecraft.compat.mixin;

import io.netty.channel.ChannelFuture;
import net.minecraft.server.network.ServerConnectionListener;
import org.openziti.minecraft.compat.Listeners;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * Test client only: sees each listener startTcpServerListener adds to the server's list, whatever bound it (vanilla's
 * TCP bootstrap or the mod's overlay one), so lan-no-tcp observes the bind itself and not only a later connect.
 * Optional: if it does not apply, {@link Listeners#seen()} stays 0 and the check says so.
 */
@Mixin(ServerConnectionListener.class)
public abstract class ServerListenersMixin {
    @ModifyArg(
        method = "startTcpServerListener",
        at = @At(value = "INVOKE", target = "Ljava/util/List;add(Ljava/lang/Object;)Z", remap = false),
        require = 0, expect = 0
    )
    private Object compat$sawListener(Object added) {
        try {
            if (added instanceof ChannelFuture f && f.channel() != null) {
                Listeners.added(f.channel().localAddress(), f.channel().getClass().getName());
            }
        } catch (Exception | LinkageError ignored) {
            // A probe never breaks hosting.
        }
        return added;
    }
}
