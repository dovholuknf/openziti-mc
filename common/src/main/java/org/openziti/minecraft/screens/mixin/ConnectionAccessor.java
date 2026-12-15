package org.openziti.minecraft.screens.mixin;

import io.netty.channel.Channel;
import net.minecraft.network.Connection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The Netty channel under a connection; private, with no getter, on 1.20 through 1.21.11. */
@Mixin(Connection.class)
public interface ConnectionAccessor {
    @Accessor("channel")
    Channel openziti$channel();
}
