package org.openziti.minecraft.voice.svc;

import org.openziti.minecraft.ModLog;
import de.maxhenkel.voicechat.api.RawUdpPacket;
import de.maxhenkel.voicechat.api.VoicechatPlugin;
import de.maxhenkel.voicechat.api.VoicechatSocket;
import de.maxhenkel.voicechat.api.events.EventRegistration;
import de.maxhenkel.voicechat.api.events.VoicechatServerStartedEvent;
import de.maxhenkel.voicechat.api.events.VoicechatServerStartingEvent;
import net.fabricmc.api.EnvType;
import net.fabricmc.loader.api.FabricLoader;
import org.openziti.minecraft.ZitiMc;
import org.openziti.minecraft.voice.VoiceAddress;
import org.openziti.minecraft.voice.VoiceMixinPlugin;

import java.io.IOException;
import java.net.SocketAddress;

/**
 * Simple Voice Chat plugin (fabric.mod.json entrypoint "voicechat"). Simple Voice Chat loads it only when that mod is
 * installed, so nothing here runs without it. The sockets themselves are chosen where Simple Voice Chat makes its
 * final choice, after every plugin ({@link VoiceSocketGate}, through the mixins in org.openziti.minecraft.voice.mixin):
 * on a server, one that also accepts voice tunnelled over OpenZiti or zrok; on a client connected over OpenZiti or
 * zrok, one that tunnels to the host instead of sending UDP. This checks those mixins are in place.
 *
 * <p>Without the server mixin (a Simple Voice Chat whose classes moved), no socket set in the starting event is safe:
 * the event cannot be cancelled, and a plugin at the same priority may run after this one and set a public socket. A
 * server that can host over OpenZiti or zrok then keeps Simple Voice Chat's server off: its socket refuses to open,
 * and if another plugin's socket got in instead, the voice server is stopped as soon as it starts.
 */
public final class ZitiVoicePlugin implements VoicechatPlugin {

    /** The socket set for the server now starting without the mixin; null when this server needs none. */
    private volatile VoicechatSocket unguardedSocket;

    @Override
    public String getPluginId() {
        return ZitiMc.MOD_ID;
    }

    @Override
    public void registerEvents(EventRegistration registration) {
        if (FabricLoader.getInstance().getEnvironmentType() == EnvType.CLIENT) {
            VoiceMixinPlugin.load("de.maxhenkel.voicechat.plugins.ClientPluginManager");
            if (VoiceMixinPlugin.applied(VoiceMixinPlugin.CLIENT_GUARD)) {
                // Only now may a Ziti game connection look like an InetSocketAddress to Simple Voice Chat: without the
                // guard it could send UDP instead, so it must keep failing to find an address.
                VoiceAddress.voiceHookReady();
            } else {
                ModLog.LOG.warn("This Simple Voice Chat version cannot be held to the OpenZiti/zrok tunnel; voice chat "
                    + "is off on OpenZiti/zrok connections");
            }
        }
        VoiceMixinPlugin.load("de.maxhenkel.voicechat.plugins.PluginManager");
        if (!VoiceMixinPlugin.applied(VoiceMixinPlugin.SERVER_GUARD)) {
            ModLog.LOG.warn("This Simple Voice Chat version's server socket cannot be held by OpenZiti MC; its voice "
                + "server stays off on a server that can host over OpenZiti/zrok");
            registration.registerEvent(VoicechatServerStartingEvent.class, this::serverStarting, Integer.MIN_VALUE);
            registration.registerEvent(VoicechatServerStartedEvent.class, this::serverStarted);
        }
    }

    private void serverStarting(VoicechatServerStartingEvent event) {
        if (!VoiceSocketGate.overlayPossible()) {
            unguardedSocket = null;
            return;
        }
        VoicechatSocket off = new DisabledSocket();
        unguardedSocket = off;
        event.setSocketImplementation(off);
    }

    private void serverStarted(VoicechatServerStartedEvent event) {
        VoicechatSocket expected = unguardedSocket;
        if (expected == null) return;
        Object used = SvcInternals.serverSocket();
        if (used == expected) return;
        if (used == null) {
            ModLog.LOG.error("Cannot tell which socket Simple Voice Chat's voice server uses; it may accept voice from "
                + "outside OpenZiti/zrok");
            return;
        }
        ModLog.LOG.error("Another Simple Voice Chat plugin set the voice socket ({}) on a server that can host over "
            + "OpenZiti/zrok; stopping Simple Voice Chat's voice server", used.getClass().getName());
        if (!SvcInternals.stopServer()) {
            ModLog.LOG.error("Could not stop Simple Voice Chat's voice server; it may accept voice from outside "
                + "OpenZiti/zrok");
        }
    }

    /** Refuses to open, so Simple Voice Chat's voice server does not start. */
    static final class DisabledSocket implements VoicechatSocket {
        @Override
        public void open(int port, String bindAddress) throws Exception {
            throw new IOException("voice chat is off: this Simple Voice Chat version cannot be held to OpenZiti/zrok");
        }

        @Override
        public RawUdpPacket read() throws Exception {
            throw new IOException("closed");
        }

        @Override
        public void send(byte[] data, SocketAddress address) {
            // never
        }

        @Override
        public int getLocalPort() {
            return -1;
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
