package org.openziti.minecraft.mixin;

import net.minecraft.client.server.IntegratedServer;
import net.minecraft.client.server.LanServerPinger;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Lets a world that no router would host go back to unpublished, so the player can open it to
 * friends again. Same field names from 1.20 to 26.4.
 */
@Mixin(IntegratedServer.class)
public interface IntegratedServerAccessor {
    @Accessor("publishedPort")
    void zitimc$setPublishedPort(int port);

    @Accessor("lanPinger")
    LanServerPinger zitimc$getLanPinger();

    @Accessor("lanPinger")
    void zitimc$setLanPinger(LanServerPinger pinger);
}
