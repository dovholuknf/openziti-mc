package org.openziti.minecraft.screens.mixin;

import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.ServerStatusPinger;
import org.openziti.minecraft.screens.ServerPings;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Minecraft up to 1.20.4: pingServer(data, onPersistentDataChange), and the server list reads
 * the data as it draws. See {@link ServerPings}.
 */
@Mixin(ServerStatusPinger.class)
public abstract class ServerStatusPingerMixin {

    @Inject(method = "pingServer", at = @At("HEAD"))
    private void openziti$pingByNetwork(ServerData data, Runnable onPersistentDataChange, CallbackInfo ci) {
        ServerPings.begin(data);
    }
}
