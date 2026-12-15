package org.openziti.minecraft.voice.mixin;

import org.openziti.minecraft.voice.svc.VoiceSocketGate;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.net.InetAddress;
import java.net.UnknownHostException;

/**
 * Simple Voice Chat resolves the server's voice address (its voice_host, which may be a name only the host's network
 * knows) before it picks a socket, and gives up on voice when that fails. Over OpenZiti or zrok the tunnel ignores
 * that address, so it gets a numeric one and no lookup.
 */
@Pseudo
@Mixin(targets = "de.maxhenkel.voicechat.voice.client.ClientVoicechatConnection", remap = false)
public abstract class ClientVoicechatConnectionMixin {

    @Redirect(method = "<init>", at = @At(value = "INVOKE",
        target = "Ljava/net/InetAddress;getByName(Ljava/lang/String;)Ljava/net/InetAddress;"), require = 0, remap = false)
    private InetAddress openziti$voiceAddress(String host) throws UnknownHostException {
        return VoiceSocketGate.voiceServerAddress(host);
    }
}
