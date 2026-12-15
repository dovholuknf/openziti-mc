package org.openziti.minecraft.compat;

import net.minecraft.nbt.CompoundTag;

import java.lang.invoke.MethodHandle;
import java.util.Optional;

/**
 * {@code CompoundTag.getString} returns {@code Optional<String>} from 1.21.5 (same intermediary name, new
 * descriptor), and {@code getStringOr} is new there. Picks whichever this version has.
 */
public final class Nbt {
    private Nbt() {}

    private static final String TAG = "net/minecraft/class_2487";
    /** 1.21.5+: getStringOr(String, String). */
    private static final MethodHandle GET_OR = Intermediary.handle(
        Intermediary.method(TAG, "method_68564", "(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;"));
    /** Up to 1.21.4: getString(String) returning String, "" when absent. */
    private static final MethodHandle GET = GET_OR != null ? null : Intermediary.handle(
        Intermediary.methodAnyReturn(TAG, "method_10558", "(Ljava/lang/String;)Ljava/lang/String;"));

    public static String getString(CompoundTag tag, String key) {
        try {
            if (GET_OR != null) return (String) GET_OR.invoke((Object) tag, key, "");
            Object v = (Object) GET.invoke((Object) tag, key);
            if (v instanceof Optional<?> o) return o.map(Object::toString).orElse("");
            return v == null ? "" : (String) v;
        } catch (Throwable t) {
            throw new IllegalStateException("CompoundTag string read failed", t);
        }
    }
}
