package org.openziti.minecraft.voice;

import io.netty.channel.AbstractChannel;
import io.netty.channel.Channel;
import org.openziti.minecraft.ZitiMc;
import org.openziti.minecraft.address.ZitiSocketAddress;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;

/**
 * Makes a dialed Ziti channel report the {@link ZitiSocketAddress} it was dialed with as its remote address. The SDK's
 * channel answers a Ziti address that is no {@link java.net.InetSocketAddress}, and Simple Voice Chat gives up on
 * such a server ("Failed to determine server address"). With this, it finds an address, and the mod's voice socket
 * finds the service to tunnel to.
 */
public final class VoiceAddress {

    private static final Field REMOTE = remoteField();
    private static volatile boolean hookReady;
    private static volatile Channel lastZiti;

    private VoiceAddress() {}

    private static Field remoteField() {
        try {
            Field f = AbstractChannel.class.getDeclaredField("remoteAddress");
            f.setAccessible(true);
            return f;
        } catch (Throwable t) {
            ZitiMc.LOG.warn("Cannot set the remote address of Ziti channels; voice chat over Ziti is off: {}", t.toString());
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

    /** True while the last Ziti game connection is open. */
    public static boolean zitiConnectionOpen() {
        Channel c = lastZiti;
        return c != null && c.isOpen();
    }

    /** Sets {@code channel}'s remote address to {@code address}, when the voice hook is ready. */
    public static void mark(Channel channel, ZitiSocketAddress address) {
        lastZiti = channel;
        if (!hookReady || REMOTE == null || !(channel instanceof AbstractChannel)) return;
        try {
            REMOTE.set(channel, address);
        } catch (Throwable t) {
            ZitiMc.LOG.debug("Could not set the remote address of {}: {}", channel, t.toString());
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
                } catch (Throwable ignored) {
                    // next field
                }
            }
        }
        return null;
    }
}
