package org.openziti.minecraft.screens.mixin;

import net.minecraft.client.server.IntegratedServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Minecraft 26.1: the published port, which isPublished() reads, for putting it back after a failed publish. */
@Mixin(IntegratedServer.class)
public interface IntegratedServerPublishAccessor {
    @Accessor("publishedPort")
    void zitimc$setPublishedPort(int port);
}
