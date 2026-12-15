package org.openziti.minecraft.compat;

import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.openziti.minecraft.ZitiMc;

import java.lang.reflect.Method;

/**
 * A system toast. {@code SystemToast.SystemToastIds} (an enum, up to 1.20.2) became {@code SystemToastId} (1.20.3),
 * so the id type and addOrUpdate's signature are looked up at runtime. getToasts() was renamed getToastManager()
 * in 1.21.2 with the same intermediary name, which this lookup does not care about. 26.x ships unobfuscated, so
 * there the classes are found by their own names, and the toast manager is on {@code Minecraft} (26.1) or on
 * {@code Gui} (26.2 and later).
 */
public final class Toasts {
    private Toasts() {}

    private static final String SYSTEM_TOAST = "net/minecraft/class_370";
    private static final String TOASTS = "net/minecraft/class_374";
    private static final String COMPONENT = "net/minecraft/class_2561";
    /** {id class, PERIODIC_NOTIFICATION field}: 1.20.3 and later, then 1.20.2 and earlier. */
    private static final String[][] IDS = {
        {"net/minecraft/class_370$class_9037", "field_47588"},
        {"net/minecraft/class_370$class_371", "field_36445"},
    };

    private static Method getToasts;
    /** On 26.x when the toast manager is on Gui: read {@code Minecraft.gui} first. */
    private static java.lang.reflect.Field guiField;
    private static Method addOrUpdate;
    private static Object periodic;
    private static boolean resolved;

    private static synchronized boolean resolve() {
        if (resolved) return addOrUpdate != null;
        resolved = true;
        try {
            getToasts = Intermediary.method("net/minecraft/class_310", "method_1566", "()L" + TOASTS + ";");
            for (String[] id : IDS) {
                Object value = Intermediary.staticField(id[0], id[1], "L" + id[0] + ";");
                Method m = Intermediary.method(SYSTEM_TOAST, "method_1990",
                    "(L" + TOASTS + ";L" + id[0] + ";L" + COMPONENT + ";L" + COMPONENT + ";)V");
                if (value != null && m != null) {
                    periodic = value;
                    addOrUpdate = m;
                    break;
                }
            }
        } catch (RuntimeException e) {
            // No intermediary names here (26.x): the named lookup below.
            getToasts = null;
            addOrUpdate = null;
        }
        if (getToasts == null || addOrUpdate == null) resolveNamed();
        if (getToasts == null || addOrUpdate == null) ZitiMc.LOG.warn("No system toast API found on this Minecraft");
        return getToasts != null && addOrUpdate != null;
    }

    private static void resolveNamed() {
        try {
            Class<?> sys = Class.forName("net.minecraft.client.gui.components.toasts.SystemToast");
            Class<?> idType = Class.forName("net.minecraft.client.gui.components.toasts.SystemToast$SystemToastId");
            Object id = idType.getField("PERIODIC_NOTIFICATION").get(null);
            Method add = null;
            for (Method m : sys.getMethods()) {
                Class<?>[] t = m.getParameterTypes();
                if (java.lang.reflect.Modifier.isStatic(m.getModifiers()) && m.getName().equals("addOrUpdate")
                    && t.length == 4 && t[1] == idType && t[2] == Component.class) add = m;
            }
            if (add == null) return;
            Class<?> managerType = add.getParameterTypes()[0];
            Method onMc = noArgReturning(Minecraft.class, managerType);
            java.lang.reflect.Field gui = null;
            Method get = onMc;
            if (get == null) {
                gui = Minecraft.class.getField("gui");
                get = noArgReturning(gui.getType(), managerType);
            }
            if (get == null) return;
            getToasts = get;
            guiField = gui;
            addOrUpdate = add;
            periodic = id;
        } catch (ReflectiveOperationException | RuntimeException e) {
            ZitiMc.LOG.debug("No named system toast API: {}", e.toString());
        }
    }

    private static Method noArgReturning(Class<?> owner, Class<?> type) {
        for (Method m : owner.getMethods()) {
            if (m.getParameterCount() == 0 && m.getReturnType() == type
                && !java.lang.reflect.Modifier.isStatic(m.getModifiers())) return m;
        }
        return null;
    }

    public static void show(Minecraft mc, Component title, Component body) {
        if (!resolve()) {
            ZitiMc.LOG.info("{}: {}", title.getString(), body == null ? "" : body.getString());
            return;
        }
        try {
            Object owner = guiField == null ? mc : guiField.get(mc);
            addOrUpdate.invoke(null, getToasts.invoke(owner), periodic, title, body);
        } catch (ReflectiveOperationException e) {
            ZitiMc.LOG.warn("Could not show a toast", e);
        }
    }
}
