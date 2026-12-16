package org.openziti.minecraft.voice;

import org.openziti.minecraft.ModLog;
import io.netty.channel.AbstractChannel;
import io.netty.channel.Channel;
import org.openziti.minecraft.address.ZitiSocketAddress;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Makes a dialed Ziti channel report the {@link ZitiSocketAddress} it was dialed with as its remote address. The SDK's
 * channel answers a Ziti address that is no {@link java.net.InetSocketAddress}, and Simple Voice Chat gives up on
 * such a server ("Failed to determine server address"). With this, it finds an address, and the mod's voice socket
 * finds the service to tunnel to.
 */
public final class VoiceAddress {

    private static final Field REMOTE = remoteField();
    private static volatile boolean hookReady;
    /** Every dialed Ziti channel still open: the play connection and any server-list ping alike. */
    private static final Set<Channel> ZITI = ConcurrentHashMap.newKeySet();

    private VoiceAddress() {}

    private static Field remoteField() {
        try {
            Field f = AbstractChannel.class.getDeclaredField("remoteAddress");
            f.setAccessible(true);
            return f;
        } catch (Exception | LinkageError t) {
            ModLog.LOG.warn("Cannot set the remote address of Ziti channels; voice chat over Ziti is off: {}", t.toString());
            return null;
        }
    }

    /**
     * Set by the mod's Simple Voice Chat plugin once the mixin that holds Simple Voice Chat's final client socket to
     * the tunnel is in place. Until then a Ziti channel keeps the SDK's address, which Simple Voice Chat refuses, so it
     * can never send that game's voice as plain UDP.
     */
    public static void voiceHookReady() {
        hookReady = true;
    }

    /**
     * True while the play connection {@code play} is an open Ziti dial. A server-list ping dials too, so the answer
     * must not follow whichever channel was dialed last. When the play connection's channel is unknown (null), true
     * while any Ziti dial is open: the fail-closed side, since the play connection may be that one.
     */
    public static boolean zitiConnectionOpen(Channel play) {
        if (play != null) return play.isOpen() && ZITI.contains(play);
        for (Channel c : ZITI) if (c.isOpen()) return true;
        return false;
    }

    /** Sets {@code channel}'s remote address to {@code address}, when the voice hook is ready. */
    public static void mark(Channel channel, ZitiSocketAddress address) {
        if (ZITI.add(channel)) channel.closeFuture().addListener(f -> ZITI.remove(channel));
        if (!hookReady || REMOTE == null || !(channel instanceof AbstractChannel)) return;
        try {
            REMOTE.set(channel, address);
        } catch (Exception | LinkageError t) {
            ModLog.LOG.debug("Could not set the remote address of {}: {}", channel, t.toString());
        }
    }

    /** The Netty channel held by a Minecraft {@code Connection}, found by type so it fits every mapping. */
    public static Channel channelOf(Object connection) {
        if (connection == null) return null;
        for (Class<?> c = connection.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers()) || !Channel.class.isAssignableFrom(f.getType())) continue;
                try {
                    f.setAccessible(true);
                    Object v = f.get(connection);
                    if (v instanceof Channel ch) return ch;
                } catch (Exception | LinkageError ignored) {
                    // next field
                }
            }
        }
        return null;
    }
}
