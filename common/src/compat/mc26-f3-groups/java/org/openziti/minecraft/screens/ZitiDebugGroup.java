package org.openziti.minecraft.screens;

import net.minecraft.client.gui.components.debug.DebugColumn;
import net.minecraft.client.gui.components.debug.DebugGroup;
import net.minecraft.network.chat.Component;

import java.util.Optional;
import java.util.OptionalInt;

/** Minecraft 26.4: the F3 group that holds the Ziti connection lines, on the left column. One instance, so F3 sees the same group every frame. */
public final class ZitiDebugGroup extends DebugGroup {
    public static final ZitiDebugGroup INSTANCE = new ZitiDebugGroup();

    private ZitiDebugGroup() {
        super(Component.literal("OpenZiti"), OptionalInt.empty(), Optional.of(DebugColumn.Side.LEFT));
    }
}
