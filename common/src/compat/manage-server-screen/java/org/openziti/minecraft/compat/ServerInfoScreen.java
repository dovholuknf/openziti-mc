package org.openziti.minecraft.compat;

/** Minecraft 1.21.9 and later: Add Server / Edit Server Info is {@code ManageServerScreen}. */
public final class ServerInfoScreen {
    private ServerInfoScreen() {}

    /** Mixin target. A constant, so it can go in an annotation. */
    public static final String TARGET = "net.minecraft.client.gui.screens.ManageServerScreen";
}
