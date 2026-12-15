package org.openziti.minecraft.voice.mixin;

import de.maxhenkel.voicechat.api.ClientVoicechatSocket;
import org.openziti.minecraft.voice.svc.VoiceSocketGate;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Simple Voice Chat's final client socket choice, after every plugin's ClientVoicechatInitializationEvent: on a game
 * connected over OpenZiti or zrok it is the tunnel (or a socket that refuses to open), whatever a plugin chose.
 */
@Pseudo
@Mixin(targets = "de.maxhenkel.voicechat.plugins.ClientPluginManager", remap = false)
public abstract class ClientPluginManagerMixin {

    @Inject(method = "getClientSocketImplementation", at = @At("RETURN"), cancellable = true, remap = false)
    private void openziti$tunnelOnly(CallbackInfoReturnable<ClientVoicechatSocket> cir) {
        ClientVoicechatSocket chosen = cir.getReturnValue();
        ClientVoicechatSocket socket = VoiceSocketGate.client(chosen);
        if (socket != chosen) cir.setReturnValue(socket);
    }
}
