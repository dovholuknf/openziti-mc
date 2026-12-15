package org.openziti.minecraft.screens.mixin;

import net.minecraft.server.network.ServerConnectionListener;
import org.openziti.minecraft.ZitiMc;
import org.openziti.minecraft.net.ListenerChildren;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Minecraft 26.2 and later can unpublish a world: unpublishServer closes every listener (the mod's Ziti one too) through
 * stopTcpServerListener, without stop(). Clears the hosted-share state there as ServerConnectionListenerMixin does on
 * stop(). Closing a listener also closes every connection it accepted, players still logging in included
 * (ListenerChildren), so nobody finishes joining after Stop Hosting. In the screens config because that config
 * already varies by version.
 */
@Mixin(ServerConnectionListener.class)
public abstract class ServerConnectionUnpublishMixin {
    @Inject(method = "stopTcpServerListener", at = @At("HEAD"))
    private void zitimc$unpublished(CallbackInfo ci) {
        // Before vanilla closes the listeners and snapshots the player list: a peer whose join is still queued on the
        // server thread is refused there (PlayerListAdmitMixin), not placed in the world.
        ListenerChildren.stopAll();
        ZitiMc.listenerStopped();
    }
}
