package org.openziti.minecraft.screens.mixin;

import io.netty.channel.ChannelFuture;
import net.minecraft.server.network.ServerConnectionListener;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.List;

/** The server's listener list, for closing what a failed Host World start left bound. */
@Mixin(ServerConnectionListener.class)
public interface ServerListenersAccessor {
    @Accessor("channels")
    List<ChannelFuture> zitimc$channels();
}
