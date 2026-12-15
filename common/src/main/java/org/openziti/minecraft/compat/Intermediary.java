package org.openziti.minecraft.compat;

import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.MappingResolver;
import org.objectweb.asm.Type;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Arrays;

/**
 * Finds Minecraft classes and members by their intermediary names, which stay the same across versions where a
 * named mapping or a signature changed. One jar serves a band of Minecraft versions, so where a method's signature
 * changed inside the band, the code looks up the shape this version has instead of linking to one. Fabric's
 * MappingResolver turns intermediary names into the runtime ones (intermediary in production, named in dev).
 */
public final class Intermediary {
    private Intermediary() {}

    private static final MappingResolver MAP = FabricLoader.getInstance().getMappingResolver();

    /** The class, or null if this version has no such class. */
    public static Class<?> cls(String intermediary) {
        try {
            return Class.forName(MAP.mapClassName("intermediary", intermediary.replace('/', '.')));
        } catch (ClassNotFoundException e) {
            return null;
        }
    }

    /**
     * A method by intermediary owner, name and descriptor (in intermediary names), or null if this version has
     * none with that exact descriptor.
     */
    public static Method method(String owner, String name, String desc) {
        Class<?> c = cls(owner);
        if (c == null) return null;
        String runtime = MAP.mapMethodName("intermediary", owner.replace('/', '.'), name, desc);
        Class<?>[] params = params(desc);
        if (params == null) return null;
        Class<?> ret = type(Type.getReturnType(desc));
        for (Class<?> k = c; k != null; k = k.getSuperclass()) {
            for (Method m : k.getDeclaredMethods()) {
                if (m.getName().equals(runtime) && Arrays.equals(m.getParameterTypes(), params)
                    && (ret == null || m.getReturnType() == ret)) {
                    m.setAccessible(true);
                    return m;
                }
            }
        }
        return null;
    }

    /** Like {@link #method}, but any return type matches; the descriptor's return type is ignored. */
    public static Method methodAnyReturn(String owner, String name, String desc) {
        Class<?> c = cls(owner);
        if (c == null) return null;
        String runtime = MAP.mapMethodName("intermediary", owner.replace('/', '.'), name, desc);
        Class<?>[] params = params(desc);
        if (params == null) return null;
        for (Class<?> k = c; k != null; k = k.getSuperclass()) {
            for (Method m : k.getDeclaredMethods()) {
                if (m.getName().equals(runtime) && Arrays.equals(m.getParameterTypes(), params)) {
                    m.setAccessible(true);
                    return m;
                }
            }
        }
        return null;
    }

    /** A static field's value by intermediary owner, name and descriptor, or null. */
    public static Object staticField(String owner, String name, String desc) {
        Class<?> c = cls(owner);
        if (c == null) return null;
        try {
            Field f = c.getDeclaredField(MAP.mapFieldName("intermediary", owner.replace('/', '.'), name, desc));
            f.setAccessible(true);
            return f.get(null);
        } catch (ReflectiveOperationException e) {
            return null;
        }
    }

    public static MethodHandle handle(Method m) {
        try {
            return m == null ? null : MethodHandles.lookup().unreflect(m);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Class<?>[] params(String desc) {
        Type[] args = Type.getArgumentTypes(desc);
        Class<?>[] out = new Class<?>[args.length];
        for (int i = 0; i < args.length; i++) {
            out[i] = type(args[i]);
            if (out[i] == null) return null;
        }
        return out;
    }

    private static Class<?> type(Type t) {
        return switch (t.getSort()) {
            case Type.VOID -> void.class;
            case Type.BOOLEAN -> boolean.class;
            case Type.CHAR -> char.class;
            case Type.BYTE -> byte.class;
            case Type.SHORT -> short.class;
            case Type.INT -> int.class;
            case Type.FLOAT -> float.class;
            case Type.LONG -> long.class;
            case Type.DOUBLE -> double.class;
            case Type.ARRAY -> {
                Class<?> e = type(t.getElementType());
                yield e == null ? null : java.lang.reflect.Array.newInstance(e, new int[t.getDimensions()]).getClass();
            }
            default -> {
                String n = t.getInternalName();
                if (n.startsWith("net/minecraft/") || n.startsWith("com/mojang/blaze3d/")) yield cls(n);
                try {
                    yield Class.forName(n.replace('/', '.'));
                } catch (ClassNotFoundException e) {
                    yield null;
                }
            }
        };
    }
}
