package org.openziti.minecraft.compat;

import net.minecraft.client.server.IntegratedServer;
import net.minecraft.server.MinecraftServer;

/** Minecraft 26.2 and later: publishServer(MultiplayerScope, port), and unpublishServer(). */
public final class Publish {
    private Publish() {}

    public static boolean publish(IntegratedServer server, int port) {
        return server.publishServer(MinecraftServer.MultiplayerScope.LAN, port);
    }

    public static boolean canStop() {
        return true;
    }

    public static boolean stop(IntegratedServer server) {
        return server.unpublishServer();
    }
}
