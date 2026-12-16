package org.openziti.minecraft.compat;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * The mod under test, reached by name. The probes run against older mod jars than the one they were built with, so
 * they cannot link to it; every name they use is spelled here, and a member that is missing says which one, instead of
 * a bare {@code NoSuchMethodException: config}.
 */
final class ModApi {
    static final String PACKAGE = "org.openziti.minecraft.";
    /** Simple names, relative to {@link #PACKAGE}. */
    static final String ZITI_MC = "ZitiMc";
    static final String NETWORK = "net.Network";

    private ModApi() {}

    static Class<?> cls(String name) throws ClassNotFoundException {
        try {
            return Class.forName(PACKAGE + name);
        } catch (ClassNotFoundException e) {
            throw new ClassNotFoundException("the mod under test has no class " + PACKAGE + name, e);
        }
    }

    /** {@code ZitiMc.config()}: the live config object. */
    static Object config() throws ReflectiveOperationException {
        return call(ZITI_MC, "config");
    }

    /** A public static method of a mod class, found by name and argument types. */
    static Object call(String cls, String method, Object... args) throws ReflectiveOperationException {
        return invoke(cls(cls), null, method, args);
    }

    private static Object invoke(Class<?> c, Object target, String method, Object[] args)
            throws ReflectiveOperationException {
        String cls = c.getSimpleName();
        Class<?>[] types = new Class<?>[args.length];
        for (int i = 0; i < args.length; i++) types[i] = args[i] == null ? null : args[i].getClass();
        for (Method m : c.getMethods()) {
            if (m.getName().equals(method) && m.getParameterCount() == args.length && accepts(m, types)) {
                return m.invoke(target, args);
            }
        }
        throw new NoSuchMethodException("the mod under test has no " + cls + "." + method + "(" + args.length
            + " args)");
    }

    /** An instance method of a mod object, found by name and argument types. */
    static Object callOn(Object target, String method, Object... args) throws ReflectiveOperationException {
        return invoke(target.getClass(), target, method, args);
    }

    /** A constant of the mod's {@code Network} enum: INTERNET, OPENZITI or ZROK. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    static Object network(String constant) throws ReflectiveOperationException {
        return Enum.valueOf((Class) cls(NETWORK), constant);
    }

    /** The mod's {@code Network} enum constants, in declaration order. */
    static Object[] networks() throws ReflectiveOperationException {
        return cls(NETWORK).getEnumConstants();
    }

    /** The config id of a {@code Network} constant, such as "openziti". */
    static String networkId(Object network) throws ReflectiveOperationException {
        return (String) get(network, "id");
    }

    /** A public instance field of {@code owner}, such as a config setting. */
    static Object get(Object owner, String field) throws ReflectiveOperationException {
        return field(owner, field).get(owner);
    }

    static void set(Object owner, String field, Object value) throws ReflectiveOperationException {
        field(owner, field).set(owner, value);
    }

    private static Field field(Object owner, String name) throws NoSuchFieldException {
        try {
            return owner.getClass().getField(name);
        } catch (NoSuchFieldException e) {
            throw new NoSuchFieldException("the mod under test has no field " + owner.getClass().getSimpleName() + "."
                + name);
        }
    }

    private static boolean accepts(Method m, Class<?>[] given) {
        Class<?>[] want = m.getParameterTypes();
        for (int i = 0; i < want.length; i++) {
            if (given[i] == null ? want[i].isPrimitive() : !box(want[i]).isAssignableFrom(given[i])) return false;
        }
        return true;
    }

    private static Class<?> box(Class<?> t) {
        if (!t.isPrimitive()) return t;
        if (t == boolean.class) return Boolean.class;
        if (t == int.class) return Integer.class;
        if (t == long.class) return Long.class;
        return t;
    }
}
