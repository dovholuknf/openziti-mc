package org.openziti.minecraft.compat;

import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.network.chat.Component;

import java.lang.invoke.MethodHandle;
import java.util.function.Function;

/**
 * {@code CycleButton.builder}: from 1.21.11 it takes the initial value and {@code withInitialValue} is gone;
 * before, the initial value is set with {@code withInitialValue}. Picks whichever this version has.
 */
public final class Cycles {
    private Cycles() {}

    private static final String CYCLE = "net/minecraft/class_5676";
    private static final String BUILDER = "net/minecraft/class_5676$class_5677";
    /** 1.21.11+: builder(Function, Object). */
    private static final MethodHandle BUILDER_INITIAL = Intermediary.handle(Intermediary.method(CYCLE, "method_32606",
        "(Ljava/util/function/Function;Ljava/lang/Object;)L" + BUILDER + ";"));
    /** Before 1.21.11: builder(Function) then withInitialValue(Object). */
    private static final MethodHandle BUILDER_PLAIN = BUILDER_INITIAL != null ? null : Intermediary.handle(
        Intermediary.method(CYCLE, "method_32606", "(Ljava/util/function/Function;)L" + BUILDER + ";"));
    private static final MethodHandle WITH_INITIAL = BUILDER_INITIAL != null ? null : Intermediary.handle(
        Intermediary.method(BUILDER, "method_32619", "(Ljava/lang/Object;)L" + BUILDER + ";"));

    @SuppressWarnings("unchecked")
    public static <T> CycleButton.Builder<T> builder(Function<T, Component> label, T initial) {
        try {
            Object b;
            if (BUILDER_INITIAL != null) {
                b = (Object) BUILDER_INITIAL.invoke((Function<?, ?>) label, (Object) initial);
            } else {
                Object plain = (Object) BUILDER_PLAIN.invoke((Function<?, ?>) label);
                b = (Object) WITH_INITIAL.invoke(plain, (Object) initial);
            }
            return (CycleButton.Builder<T>) b;
        } catch (Throwable t) {
            throw new IllegalStateException("CycleButton.builder failed", t);
        }
    }
}
