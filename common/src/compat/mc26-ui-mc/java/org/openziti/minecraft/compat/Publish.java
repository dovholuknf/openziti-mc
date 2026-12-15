package org.openziti.minecraft.compat;

import net.minecraft.client.server.IntegratedServer;

/** Minecraft 26.1: publishServer(GameType, allowCommands, port); a published world cannot be unpublished. */
public final class Publish {
    private Publish() {}

    public static boolean publish(IntegratedServer server, int port) {
        return server.publishServer(server.getDefaultGameType(), false, port);
    }

    public static boolean canStop() {
        return false;
    }

    public static boolean stop(IntegratedServer server) {
        return false;
    }
}
