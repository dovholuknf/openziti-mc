package org.openziti.minecraft.compat;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.toasts.SystemToast;
import net.minecraft.network.chat.Component;

/** A system toast. */
public final class Toasts {
    private Toasts() {}

    public static void show(Minecraft mc, Component title, Component body) {
        SystemToast.addOrUpdate(ClientUi.toasts(mc), SystemToast.SystemToastId.PERIODIC_NOTIFICATION, title, body);
    }
}
