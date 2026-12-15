package org.openziti.minecraft.screens.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.ServerStatusPinger;
import org.openziti.minecraft.screens.ServerPings;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Minecraft 1.20.5 and later: pingServer(data, onPersistentDataChange, onPingResult), with an event loop argument
 * added in 1.21.11. The arguments are read with {@code @Local} so one jar fits both. See {@link ServerPings}.
 */
@Mixin(ServerStatusPinger.class)
public abstract class ServerStatusPingerMixin {

    @Inject(method = "pingServer", at = @At("HEAD"))
    private void openziti$pingByNetwork(CallbackInfo ci, @Local(argsOnly = true) ServerData data) {
        ServerPings.begin(data);
    }
}
