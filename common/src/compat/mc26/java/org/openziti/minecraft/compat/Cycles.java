package org.openziti.minecraft.compat;

import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.network.chat.Component;

import java.util.function.Function;

/** {@code CycleButton.builder} with its initial value; 26.x has the (Function, T) form only. */
public final class Cycles {
    private Cycles() {}

    public static <T> CycleButton.Builder<T> builder(Function<T, Component> label, T initial) {
        return CycleButton.builder(label, initial);
    }
}
