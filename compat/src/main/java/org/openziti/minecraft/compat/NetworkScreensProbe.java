package org.openziti.minecraft.compat;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.network.chat.Component;
import net.minecraft.world.Difficulty;
import net.minecraft.world.flag.FeatureFlagSet;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.levelgen.WorldDimensions;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.util.function.Function;

/**
 * The mod's Network screens: Add Server (EditServerScreen, ManageServerScreen from 1.21.9) and Open to LAN. The probe
 * is compiled against each target, but these APIs change shape between versions, so the screens and the test world
 * are built by reflection, matching constructors and methods by their parameter types (production names are
 * intermediary, so not by name). The mod's own fields and methods (zitimc$...) keep their names in every jar.
 */
final class NetworkScreensProbe {
    private NetworkScreensProbe() {}

    private static final String[] SERVER_INFO_SCREENS = {
        "net.minecraft.client.gui.screens.ManageServerScreen",
        "net.minecraft.client.gui.screens.EditServerScreen",
        "net.minecraft.class_422",
    };

    /** The mod's network values, Internet / LAN, OpenZiti, zrok. */
    static Object[] networks() throws Exception {
        return Class.forName("org.openziti.minecraft.net.Network").getEnumConstants();
    }

    /** Add Server, as the server list opens it for a new entry. */
    static Screen addServerScreen(Screen parent) throws Exception {
        Class<?> cls = null;
        for (String name : SERVER_INFO_SCREENS) {
            try {
                cls = Class.forName(name);
                break;
            } catch (ClassNotFoundException ignored) {
            }
        }
        if (cls == null) throw new IllegalStateException("no EditServerScreen / ManageServerScreen");
        ServerData data = serverData();
        for (Constructor<?> c : cls.getConstructors()) {
            Class<?>[] types = c.getParameterTypes();
            Object[] args = new Object[types.length];
            boolean ok = true;
            for (int i = 0; i < types.length && ok; i++) {
                Class<?> t = types[i];
                if (Screen.class.isAssignableFrom(t)) args[i] = parent;
                else if (t == ServerData.class) args[i] = data;
                else if (Component.class.isAssignableFrom(t)) args[i] = Component.literal("Add Server");
                else if (t.isInterface()) args[i] = noop(t);
                else ok = false;
            }
            if (ok) return (Screen) c.newInstance(args);
        }
        throw new IllegalStateException("no usable constructor on " + cls.getName());
    }

    /** A new, empty server entry: (name, ip, boolean lan) up to 1.20.1, (name, ip, Type) after. */
    private static ServerData serverData() throws Exception {
        for (Constructor<?> c : ServerData.class.getConstructors()) {
            Class<?>[] types = c.getParameterTypes();
            if (types.length != 3 || types[0] != String.class || types[1] != String.class) continue;
            Object third = types[2] == boolean.class ? Boolean.FALSE
                : types[2].isEnum() ? types[2].getEnumConstants()[0] : null;
            if (third != null) return (ServerData) c.newInstance("Compat Probe", "", third);
        }
        throw new IllegalStateException("no ServerData(String, String, ...) constructor");
    }

    private static Object noop(Class<?> iface) {
        return Proxy.newProxyInstance(iface.getClassLoader(), new Class<?>[]{iface}, (proxy, m, a) -> {
            if (m.getDeclaringClass() == Object.class) {
                return switch (m.getName()) {
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == a[0];
                    default -> "noop " + iface.getSimpleName();
                };
            }
            return null;
        });
    }

    /**
     * Switches one of the mod's screens to a network, the way its Network button does: sets the mixin's field, shows
     * the value on the button and runs the screen's layout method ({@code zitimc$sync} or {@code zitimc$layout}).
     */
    static void selectNetwork(Screen screen, Object network, String layoutMethod) throws Exception {
        Field f = field(screen.getClass(), "zitimc$network");
        f.set(screen, network);
        Field b = field(screen.getClass(), "zitimc$networkButton");
        Object button = b.get(screen);
        if (button instanceof net.minecraft.client.gui.components.CycleButton<?> cycle) {
            @SuppressWarnings("unchecked")
            net.minecraft.client.gui.components.CycleButton<Object> c = (net.minecraft.client.gui.components.CycleButton<Object>) cycle;
            c.setValue(network);
        }
        Method m = method(screen.getClass(), layoutMethod);
        m.invoke(screen);
    }

    private static Field field(Class<?> cls, String name) throws NoSuchFieldException {
        for (Class<?> c = cls; c != null; c = c.getSuperclass()) {
            try {
                Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                return f;
            } catch (NoSuchFieldException ignored) {
            }
        }
        throw new NoSuchFieldException(cls.getName() + "." + name + " (did the mod's mixin apply?)");
    }

    private static Method method(Class<?> cls, String name) throws NoSuchMethodException {
        for (Class<?> c = cls; c != null; c = c.getSuperclass()) {
            for (Method m : c.getDeclaredMethods()) {
                if (m.getName().equals(name) && m.getParameterCount() == 0) {
                    m.setAccessible(true);
                    return m;
                }
            }
        }
        throw new NoSuchMethodException(cls.getName() + "." + name + "() (did the mod's mixin apply?)");
    }

    /**
     * Starts a fresh creative singleplayer world, which Open to LAN needs. WorldOpenFlows.createFreshLevel gained a
     * parameter in 1.20.5 and its dimension factory's argument type changed, so it is found and called by shape.
     */
    static void createWorld(Minecraft mc, String name) throws Exception {
        Object flows = mc.createWorldOpenFlows();
        for (Method m : flows.getClass().getMethods()) {
            Class<?>[] types = m.getParameterTypes();
            if (indexOf(types, LevelSettings.class) < 0 || indexOf(types, WorldOptions.class) < 0) continue;
            Object[] args = new Object[types.length];
            for (int i = 0; i < types.length; i++) {
                Class<?> t = types[i];
                if (t == String.class) args[i] = name;
                else if (t == LevelSettings.class) args[i] = levelSettings(name);
                else if (t == WorldOptions.class) args[i] = worldOptions();
                else if (t == Function.class) args[i] = dimensions();
                else if (Screen.class.isAssignableFrom(t)) args[i] = new TitleScreen();
                else throw new IllegalStateException("createFreshLevel parameter " + t.getName());
            }
            m.invoke(flows, args);
            return;
        }
        throw new IllegalStateException("no WorldOpenFlows method taking LevelSettings and WorldOptions");
    }

    private static int indexOf(Class<?>[] types, Class<?> t) {
        for (int i = 0; i < types.length; i++) if (types[i] == t) return i;
        return -1;
    }

    private static Object levelSettings(String name) throws Exception {
        StringBuilder missing = new StringBuilder();
        for (Constructor<?> c : LevelSettings.class.getConstructors()) {
            Class<?>[] types = c.getParameterTypes();
            Object[] args = new Object[types.length];
            boolean ok = true;
            for (int i = 0; i < types.length && ok; i++) {
                Class<?> t = types[i];
                if (t == String.class) args[i] = name;
                else if (t == GameType.class) args[i] = GameType.CREATIVE;
                else if (t == boolean.class) args[i] = Boolean.FALSE;
                else if (t == Difficulty.class) args[i] = Difficulty.PEACEFUL;
                else if ((args[i] = defaultOf(t)) == null) {
                    ok = false;
                    missing.append(missing.length() == 0 ? "" : ", ").append(t.getName());
                }
            }
            if (ok) return c.newInstance(args);
        }
        throw new IllegalStateException("no usable LevelSettings constructor; no default for " + missing);
    }

    /**
     * A default for one of LevelSettings' other parameters (GameRules, WorldDataConfiguration): a public static
     * final field of that type ("DEFAULT"), else a constructor taking nothing, or only such defaults.
     */
    private static Object defaultOf(Class<?> t) {
        // GameRules takes a FeatureFlagSet from 1.21.2; its default lives on FeatureFlags, not on the type.
        if (t == FeatureFlagSet.class) return FeatureFlags.DEFAULT_FLAGS;
        for (Field f : t.getFields()) {
            if (Modifier.isStatic(f.getModifiers()) && f.getType() == t) {
                try {
                    return f.get(null);
                } catch (Exception ignored) {
                }
            }
        }
        for (Constructor<?> c : t.getConstructors()) {
            Class<?>[] types = c.getParameterTypes();
            Object[] args = new Object[types.length];
            boolean ok = true;
            for (int i = 0; i < types.length && ok; i++) {
                if (types[i] == t || (args[i] = defaultOf(types[i])) == null) ok = false;
            }
            if (ok) {
                try {
                    return c.newInstance(args);
                } catch (Exception ignored) {
                }
            }
        }
        return null;
    }

    private static Object worldOptions() throws Exception {
        for (Constructor<?> c : WorldOptions.class.getConstructors()) {
            Class<?>[] t = c.getParameterTypes();
            if (t.length == 3 && t[0] == long.class && t[1] == boolean.class && t[2] == boolean.class) {
                return c.newInstance(1234L, false, false);
            }
        }
        throw new IllegalStateException("no WorldOptions(long, boolean, boolean)");
    }

    /** The world type: the first WorldPresets factory (registry access in, WorldDimensions out) that accepts it. */
    private static Function<Object, Object> dimensions() {
        return registries -> {
            for (Method m : WorldPresets.class.getMethods()) {
                if (!Modifier.isStatic(m.getModifiers()) || m.getReturnType() != WorldDimensions.class
                    || m.getParameterCount() != 1 || !m.getParameterTypes()[0].isInstance(registries)) continue;
                try {
                    return m.invoke(null, registries);
                } catch (Exception e) {
                    throw new IllegalStateException("WorldPresets factory failed", e);
                }
            }
            throw new IllegalStateException("no WorldPresets factory for " + registries.getClass().getName());
        };
    }
}
