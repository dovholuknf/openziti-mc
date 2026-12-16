package org.openziti.minecraft.mixin;

import net.minecraft.client.server.LanServerPinger;
import org.openziti.minecraft.ZitiMc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.net.DatagramSocket;
import java.net.SocketException;

/**
 * Vanilla's LAN advert multicasts "a game on port N" and binds a UDP socket on every interface (another firewall
 * prompt). A world hosted on zrok or OpenZiti has no port to advertise, so the socket stays unbound and the thread
 * ends at once. The bind of the overlay listener runs before the pinger is made, so {@code hostingOnOverlay()} is set.
 */
@Mixin(LanServerPinger.class)
public abstract class LanServerPingerMixin {

    @Redirect(method = "<init>", at = @At(value = "NEW", target = "java/net/DatagramSocket"))
    private DatagramSocket zitimc$socket() throws SocketException {
        return ZitiMc.hostingOnOverlay() ? new DatagramSocket(null) : new DatagramSocket();
    }

    @Inject(method = "run", at = @At("HEAD"), cancellable = true)
    private void zitimc$noAdvert(CallbackInfo ci) {
        if (ZitiMc.hostingOnOverlay()) ci.cancel();
    }
}
