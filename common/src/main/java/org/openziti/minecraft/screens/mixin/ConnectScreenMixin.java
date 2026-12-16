package org.openziti.minecraft.screens.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import org.openziti.minecraft.net.DialPlan;
import org.openziti.minecraft.net.NetworkHolder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Tells the resolver which network the server being joined uses. */
@Mixin(ConnectScreen.class)
public abstract class ConnectScreenMixin {

    // Arguments by type: 1.20.5 added a TransferState argument, so the full list differs by version.
    @Inject(method = "startConnecting", at = @At("HEAD"))
    private static void openziti$registerNetwork(CallbackInfo ci, @Local(argsOnly = true) ServerAddress address,
                                                 @Local(argsOnly = true) ServerData data) {
        if (data == null) return;
        NetworkHolder h = (NetworkHolder) data;
        // An entry without a saved network (Direct Connect, or saved before the mod stored one) is judged from the
        // full address, so "myserver:25565" stays Internet / LAN and a bare "myserver" is refused.
        DialPlan.Target target = h.openziti$network() != null
            ? new DialPlan.Target(h.openziti$network(), h.openziti$identity())
            : DialPlan.unsaved(data.ip, h.openziti$identity());
        DialPlan.register(address.getHost(), target);
    }
}
