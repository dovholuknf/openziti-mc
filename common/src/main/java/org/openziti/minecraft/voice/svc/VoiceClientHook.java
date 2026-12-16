package org.openziti.minecraft.voice.svc;

import org.openziti.minecraft.ModLog;
import de.maxhenkel.voicechat.api.ClientVoicechatSocket;
import de.maxhenkel.voicechat.api.RawUdpPacket;
import io.netty.channel.Channel;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.Connection;
import org.openziti.minecraft.address.ZitiSocketAddress;
import org.openziti.minecraft.voice.VoiceAddress;

import java.io.IOException;
import java.net.SocketAddress;

/** Client only: picks the voice socket for the server this game is connected to. */
final class VoiceClientHook {
    private VoiceClientHook() {}

    /**
     * A tunnel socket when the game is connected over OpenZiti or zrok, null for any other connection (Simple Voice
     * Chat's own UDP). Fails closed: if the connection cannot be read while a Ziti connection is up, a socket that
     * refuses to open, so voice is off rather than on plain UDP.
     */
    static ClientVoicechatSocket socketForCurrentServer() {
        Object remote = currentRemote();
        if (remote instanceof ZitiSocketAddress server) {
            ModLog.LOG.info("Voice chat goes over {} service '{}'", server.getNetwork().hostLabel,
                server.getServiceName());
            return new ZitiVoiceClientSocket(server);
        }
        if (remote != null || !VoiceAddress.zitiConnectionOpen(playChannel())) return null;
        ModLog.LOG.warn("Voice chat is off: this game is connected over OpenZiti/zrok but its voice tunnel cannot "
            + "be set up");
        return new ClosedSocket();
    }

    /** True when this game is connected over OpenZiti or zrok (or may be, when the connection cannot be read). */
    static boolean overZiti() {
        Object remote = currentRemote();
        return remote instanceof ZitiSocketAddress || (remote == null && VoiceAddress.zitiConnectionOpen(playChannel()));
    }

    /** The play connection's channel; null when there is none or it cannot be read. */
    private static Channel playChannel() {
        try {
            ClientPacketListener listener = Minecraft.getInstance().getConnection();
            Connection connection = listener != null ? listener.getConnection() : null;
            return connection != null ? VoiceAddress.channelOf(connection) : null;
        } catch (Exception | LinkageError t) {
            return null;
        }
    }

    /** The game connection's remote address; null when there is none or it cannot be read. */
    private static SocketAddress currentRemote() {
        try {
            ClientPacketListener listener = Minecraft.getInstance().getConnection();
            Connection connection = listener != null ? listener.getConnection() : null;
            Channel channel = connection != null ? VoiceAddress.channelOf(connection) : null;
            return channel != null ? channel.remoteAddress()
                : connection != null ? connection.getRemoteAddress() : null;
        } catch (Exception | LinkageError t) {
            ModLog.LOG.warn("Could not tell how this game is connected: {}", t.toString());
            return null;
        }
    }

    /** Refuses to open, so Simple Voice Chat gives up on voice for this connection. */
    static final class ClosedSocket implements ClientVoicechatSocket {
        @Override
        public void open() throws Exception {
            throw new IOException("voice over OpenZiti/zrok is not available");
        }

        @Override
        public RawUdpPacket read() throws Exception {
            throw new IOException("closed");
        }

        @Override
        public void send(byte[] data, SocketAddress address) {
            // never on plain UDP
        }

        @Override
        public void close() {
        }

        @Override
        public boolean isClosed() {
            return true;
        }
    }
}
