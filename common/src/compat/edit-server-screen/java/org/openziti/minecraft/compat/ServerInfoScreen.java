package org.openziti.minecraft.compat;

/** Minecraft up to 1.21.8: Add Server / Edit Server Info is {@code EditServerScreen}. */
public final class ServerInfoScreen {
    private ServerInfoScreen() {}

    /** Mixin target. A constant, so it can go in an annotation. */
    public static final String TARGET = "net.minecraft.client.gui.screens.EditServerScreen";
}
