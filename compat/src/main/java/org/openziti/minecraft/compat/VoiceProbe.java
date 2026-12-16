package org.openziti.minecraft.compat;

import de.maxhenkel.voicechat.api.VoicechatConnection;
import de.maxhenkel.voicechat.api.VoicechatPlugin;
import de.maxhenkel.voicechat.api.VoicechatServerApi;
import de.maxhenkel.voicechat.api.audiochannel.StaticAudioChannel;
import de.maxhenkel.voicechat.api.events.ClientReceiveSoundEvent;
import de.maxhenkel.voicechat.api.events.ClientVoicechatConnectionEvent;
import de.maxhenkel.voicechat.api.events.EventRegistration;
import de.maxhenkel.voicechat.api.events.PlayerConnectedEvent;
import de.maxhenkel.voicechat.api.opus.OpusEncoder;
import net.fabricmc.api.EnvType;
import net.fabricmc.loader.api.FabricLoader;

import java.util.UUID;

/**
 * Simple Voice Chat checks for a live run (-Dopenziti.compat.voice=true), loaded by Simple Voice Chat as a plugin.
 * Server side (a dedicated server or a LAN host's integrated server): when a player's voice chat connects, it plays
 * {@link #FRAMES} frames of a tone to that player through a static audio channel. Client side: records that its
 * voice chat connected and counts the sound frames it receives.
 */
public final class VoiceProbe implements VoicechatPlugin {
    static final int FRAMES = 150;

    @Override
    public String getPluginId() {
        return "openziti_compat_probe";
    }

    @Override
    public void registerEvents(EventRegistration registration) {
        if (!VoiceResults.enabled()) return;
        registration.registerEvent(PlayerConnectedEvent.class, this::playerConnected);
        if (FabricLoader.getInstance().getEnvironmentType() == EnvType.CLIENT) {
            registration.registerEvent(ClientVoicechatConnectionEvent.class, e -> {
                CompatChecks.LOG.info("compat voice: client voice chat connected={}", e.isConnected());
                if (e.isConnected()) {
                    // Audio counts for this connection only.
                    VoiceResults.RECEIVED.set(0);
                    VoiceResults.connected = true;
                    CompatChecks.record("voice-connected", true, "Simple Voice Chat connected");
                    if (VoiceResults.joining()) {
                        // Simple Voice Chat connects only after the host answered. Over the share, those answers
                        // came through this connection's own socket, which must be the tunnel.
                        Object socket = currentSocket();
                        long frames = tunnelFramesIn(socket);
                        VoiceResults.overTunnel = frames > 0;
                        CompatChecks.record("voice-over-tunnel", frames > 0, frames > 0
                            ? frames + " datagrams came through this connection's voice tunnel"
                            : "voice connected on " + (socket == null ? "an unknown socket"
                                : socket.getClass().getName()) + ", not the tunnel");
                    }
                }
            });
            // Simple Voice Chat dispatches the exact subclass, so a listener on ClientReceiveSoundEvent sees nothing.
            registration.registerEvent(ClientReceiveSoundEvent.StaticSound.class, e -> soundReceived());
            registration.registerEvent(ClientReceiveSoundEvent.EntitySound.class, e -> soundReceived());
            registration.registerEvent(ClientReceiveSoundEvent.LocationalSound.class, e -> soundReceived());
        }
    }

    private static void soundReceived() {
        int n = VoiceResults.RECEIVED.incrementAndGet();
        if (n == 1 || n % 25 == 0) CompatChecks.LOG.info("compat voice: {} sound frames received", n);
        if (n == VoiceResults.ENOUGH) CompatChecks.record("voice-audio-in", true, n + " sound frames received");
    }

    private void playerConnected(PlayerConnectedEvent event) {
        VoicechatServerApi api = event.getVoicechat();
        VoicechatConnection connection = event.getConnection();
        String name = connection.getPlayer().getUuid().toString();
        CompatChecks.LOG.info("compat voice: server sees voice chat of player {}; tunnels now {}", name, tunnels());
        CompatChecks.record("voice-server-player-" + name, true, "connected; voice tunnels open: " + tunnels());
        Thread t = new Thread(() -> playTone(api, connection), "openziti-compat-tone");
        t.setDaemon(true);
        t.start();
    }

    private static void playTone(VoicechatServerApi api, VoicechatConnection connection) {
        try {
            // Let the client finish its connection check first.
            Thread.sleep(2000);
            StaticAudioChannel channel = api.createStaticAudioChannel(UUID.randomUUID(),
                connection.getPlayer().getServerLevel(), connection);
            if (channel == null) {
                CompatChecks.LOG.warn("compat voice: no static audio channel for {}", connection.getPlayer().getUuid());
                return;
            }
            OpusEncoder encoder = api.createEncoder();
            short[] frame = new short[960];
            long next = System.nanoTime();
            for (int i = 0; i < FRAMES; i++) {
                for (int s = 0; s < frame.length; s++) {
                    frame[s] = (short) (Math.sin(2 * Math.PI * 440 * (i * 960 + s) / 48000.0) * 8000);
                }
                channel.send(encoder.encode(frame));
                next += 20_000_000L;
                long wait = next - System.nanoTime();
                if (wait > 0) Thread.sleep(wait / 1_000_000L, (int) (wait % 1_000_000L));
            }
            channel.flush();
            encoder.close();
            CompatChecks.LOG.info("compat voice: sent {} tone frames to {}", FRAMES, connection.getPlayer().getUuid());
        } catch (Exception | LinkageError t) {
            CompatChecks.LOG.warn("compat voice: tone failed: {}", t.toString());
        }
    }

    /** The socket of Simple Voice Chat's current client connection, through reflection; null when unknown. */
    private static Object currentSocket() {
        try {
            Object client = Class.forName("de.maxhenkel.voicechat.voice.client.ClientManager").getMethod("getClient")
                .invoke(null);
            Object connection = client.getClass().getMethod("getConnection").invoke(client);
            return connection.getClass().getMethod("getSocket").invoke(connection);
        } catch (Exception | LinkageError t) {
            CompatChecks.LOG.warn("compat voice: cannot read the voice connection's socket: {}", t.toString());
            return null;
        }
    }

    /** Datagrams {@code socket} received through the tunnel; -1 when it is not the mod's tunnel socket. */
    private static long tunnelFramesIn(Object socket) {
        if (socket == null || !socket.getClass().getName().equals(
            "org.openziti.minecraft.voice.svc.ZitiVoiceClientSocket")) return -1;
        try {
            return ((Number) socket.getClass().getMethod("framesIn").invoke(socket)).longValue();
        } catch (Exception | LinkageError t) {
            return -1;
        }
    }

    /** VoiceHost.tunnels() in the mod under test, through reflection. */
    private static Object tunnels() {
        try {
            return ModApi.call("voice.VoiceHost", "tunnels");
        } catch (Exception | LinkageError t) {
            return "n/a (" + t.getClass().getSimpleName() + ")";
        }
    }
}
