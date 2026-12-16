package org.openziti.minecraft.voice.svc;

import org.openziti.minecraft.ModLog;
import de.maxhenkel.voicechat.api.ClientVoicechatSocket;
import de.maxhenkel.voicechat.api.VoicechatSocket;
import net.fabricmc.api.EnvType;
import net.fabricmc.loader.api.FabricLoader;
import org.openziti.minecraft.ZitiMc;

import java.net.InetAddress;
import java.net.UnknownHostException;

/**
 * Where Simple Voice Chat's final socket choices meet this mod (called from the mixins in
 * org.openziti.minecraft.voice.mixin). These run after every plugin's event, so no plugin can put voice of a game on
 * OpenZiti or zrok back on plain UDP, or open an overlay-only host's voice to the network.
 */
public final class VoiceSocketGate {
    private VoiceSocketGate() {}

    /** The client socket Simple Voice Chat uses: the tunnel on a Ziti connection, else what it chose. */
    public static ClientVoicechatSocket client(ClientVoicechatSocket chosen) {
        if (chosen instanceof ZitiVoiceClientSocket) return chosen;
        ClientVoicechatSocket socket = VoiceClientHook.socketForCurrentServer();
        if (socket == null) return chosen;
        if (chosen != null && !isDefault(chosen)) {
            ModLog.LOG.warn("Replacing the voice socket another Simple Voice Chat plugin set ({}): this game is "
                + "connected over OpenZiti/zrok, and voice must not leave it", chosen.getClass().getName());
        }
        return socket;
    }

    /**
     * True when this server can host over OpenZiti or zrok: an integrated server (a world may open to LAN on either
     * later), or a dedicated server with {@code serverEnabled}.
     */
    public static boolean overlayPossible() {
        boolean dedicated = FabricLoader.getInstance().getEnvironmentType() == EnvType.SERVER;
        return !dedicated || ZitiMc.config().serverEnabled;
    }

    /**
     * The server socket Simple Voice Chat uses: the mod's on an integrated server and on a dedicated server that
     * hosts over OpenZiti or zrok; what Simple Voice Chat chose on a dedicated server that does not.
     */
    public static VoicechatSocket server(VoicechatSocket chosen) {
        boolean dedicated = FabricLoader.getInstance().getEnvironmentType() == EnvType.SERVER;
        if (!overlayPossible()) return chosen;
        if (chosen instanceof ZitiVoiceServerSocket) return chosen;
        if (chosen != null && !isDefault(chosen)) {
            ModLog.LOG.warn("Replacing the voice socket another Simple Voice Chat plugin set ({}): this server hosts "
                + "over OpenZiti/zrok, and voice must be no wider open than the game", chosen.getClass().getName());
        }
        return new ZitiVoiceServerSocket(dedicated);
    }

    /**
     * The voice server address Simple Voice Chat resolves before it picks a socket. Over OpenZiti or zrok the tunnel
     * ignores it, so it is loopback, with no lookup of a voice_host the client may not be able to resolve.
     */
    public static InetAddress voiceServerAddress(String host) throws UnknownHostException {
        if (VoiceClientHook.overZiti()) return InetAddress.getLoopbackAddress();
        return InetAddress.getByName(host);
    }

    /** Simple Voice Chat's own socket (no plugin set one), or its development wrapper. */
    private static boolean isDefault(Object socket) {
        String name = socket.getClass().getName();
        return name.startsWith("de.maxhenkel.voicechat.");
    }
}
