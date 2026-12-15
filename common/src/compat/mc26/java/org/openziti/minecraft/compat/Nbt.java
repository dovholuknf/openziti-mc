package org.openziti.minecraft.compat;

import net.minecraft.nbt.CompoundTag;

/** A string from a tag, "" when absent. */
public final class Nbt {
    private Nbt() {}

    public static String getString(CompoundTag tag, String key) {
        return tag.getStringOr(key, "");
    }
}
