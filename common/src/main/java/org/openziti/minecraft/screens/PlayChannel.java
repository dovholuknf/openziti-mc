package org.openziti.minecraft.screens;

import io.netty.channel.Channel;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import org.openziti.minecraft.screens.mixin.ConnectionAccessor;

/** The Netty channel of the connection this client plays on, for {@code ConnectionInfo}. Client only. */
public final class PlayChannel {
    private PlayChannel() {}

    /** Null on the title screen and while no world is joined. */
    public static Channel current() {
        return of(Minecraft.getInstance().getConnection());
    }

    public static Channel of(ClientPacketListener listener) {
        if (listener == null || listener.getConnection() == null) return null;
        return ((ConnectionAccessor) listener.getConnection()).openziti$channel();
    }
}
