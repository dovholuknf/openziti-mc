package org.openziti.minecraft.screens.mixin;

import net.minecraft.client.gui.screens.multiplayer.ServerSelectionList;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.network.chat.Component;
import org.openziti.minecraft.screens.ServerPings;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * A ping that failed for a reason the mod knows (zrok refused this account, nobody is hosting) shows that reason
 * instead of "Can't connect to server", as the entry's text and the red icon's tooltip. Minecraft 1.20.5
 * and later, where the entry refreshes its status after each ping.
 */
@Mixin(ServerSelectionList.OnlineServerEntry.class)
public abstract class OnlineServerEntryMixin {

    @Shadow @Final private ServerData serverData;
    @Shadow private Component statusIconTooltip;

    @Inject(method = "refreshStatus", at = @At("TAIL"))
    private void openziti$pingNote(CallbackInfo ci) {
        Component note = ServerPings.applyNote(serverData);
        if (note != null) statusIconTooltip = note;
    }
}
