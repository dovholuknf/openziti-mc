package org.openziti.minecraft.screens;

/**
 * Lets a screen refresh state derived from files and other slow reads when something it depends on changed, not on
 * every frame. The screen folds the cheap values the refresh reads into an int ({@link #mix}) and asks {@link #due};
 * a change it cannot see in that key (a picker finishing its check) calls {@link #markDirty}.
 */
public final class UpdateGate {
    private boolean dirty = true;
    private int last;

    /** The next {@link #due} answers true. */
    public void markDirty() {
        dirty = true;
    }

    /** True when {@code key} differs from the one last answered true for, or after {@link #markDirty}. */
    public boolean due(int key) {
        if (!dirty && key == last) return false;
        dirty = false;
        last = key;
        return true;
    }

    /** Folds {@code v} into {@code h}. Strings hash from their cached value, so a frame allocates nothing. */
    public static int mix(int h, Object v) {
        return h * 31 + (v == null ? 0 : v.hashCode());
    }

    public static int mix(int h, boolean v) {
        return h * 31 + (v ? 1 : 0);
    }
}
