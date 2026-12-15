package org.openziti.minecraft.voice.mixin;

import de.maxhenkel.voicechat.api.VoicechatSocket;
import org.openziti.minecraft.voice.svc.VoiceSocketGate;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Simple Voice Chat's final server socket choice, after every plugin's VoicechatServerStartingEvent: while this mod
 * hosts over OpenZiti or zrok it is the mod's socket, so voice is no wider open than the game.
 */
@Pseudo
@Mixin(targets = "de.maxhenkel.voicechat.plugins.PluginManager", remap = false)
public abstract class PluginManagerMixin {

    @Inject(method = "getSocketImplementation", at = @At("RETURN"), cancellable = true, remap = false)
    private void openziti$overlaySocket(CallbackInfoReturnable<VoicechatSocket> cir) {
        VoicechatSocket chosen = cir.getReturnValue();
        VoicechatSocket socket = VoiceSocketGate.server(chosen);
        if (socket != chosen) cir.setReturnValue(socket);
    }
}
