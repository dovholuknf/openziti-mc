package org.openziti.minecraft.screens;

import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.contents.TranslatableContents;
import org.openziti.minecraft.ZitiMc;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * The one place that finds vanilla's own widgets on a screen we extend. Vanilla builds them as locals in
 * {@code init}, so there is no field to {@code @Shadow}; each is found by what it is (type, translation key,
 * message). A widget that is not found is logged by name, so a vanilla change shows up in the log and not as a button
 * that silently stays where it was.
 */
public final class VanillaWidgets {
    private VanillaWidgets() {}

    /** The vanilla Start button of Open to LAN, by its {@code lanServer.start} key; null (and logged) if absent. */
    public static Button lanStart(List<? extends GuiEventListener> children) {
        return found("Open to LAN Start button", first(children, Button.class, b ->
            b.getMessage().getContents() instanceof TranslatableContents tc && "lanServer.start".equals(tc.getKey())));
    }

    /** The widgets of Open to LAN's top row (y = 100), other than {@code start}; they move when the form grows. */
    public static List<AbstractWidget> lanTopRow(List<? extends GuiEventListener> children, Button start) {
        List<AbstractWidget> row = new ArrayList<>();
        for (GuiEventListener l : children) {
            if (l != start && l instanceof AbstractWidget w && w.getY() == 100) row.add(w);
        }
        if (row.isEmpty()) ZitiMc.LOG.warn("Open to LAN: no widget found at y=100; the top row will not move");
        return row;
    }

    /** The Resource Packs cycle button of Edit Server, the only {@link CycleButton} vanilla puts there. */
    public static AbstractWidget resourcePacks(List<? extends GuiEventListener> children) {
        return found("Edit Server Resource Packs button", first(children, CycleButton.class, c -> true));
    }

    /** The Cancel button of Edit Server, by its message, ignoring {@code ours} (the Done button we keep). */
    public static Button cancel(List<? extends GuiEventListener> children, Button ours) {
        return found("Edit Server Cancel button", first(children, Button.class, b ->
            b != ours && b.getMessage().equals(CommonComponents.GUI_CANCEL)));
    }

    /** The last child of {@code type} that passes {@code match}, or null. */
    private static <T> T first(List<? extends GuiEventListener> children, Class<T> type, Predicate<T> match) {
        T hit = null;
        for (GuiEventListener l : children) {
            if (type.isInstance(l) && match.test(type.cast(l))) hit = type.cast(l);
        }
        return hit;
    }

    private static <T> T found(String what, T widget) {
        if (widget == null) ZitiMc.LOG.warn("Vanilla widget not found: {}. The screen layout may be off.", what);
        return widget;
    }
}
