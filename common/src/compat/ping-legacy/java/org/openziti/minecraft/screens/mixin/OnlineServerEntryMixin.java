package org.openziti.minecraft.screens.mixin;

import net.minecraft.client.gui.screens.multiplayer.ServerSelectionList;
import net.minecraft.client.multiplayer.ServerData;
import org.openziti.minecraft.screens.ServerPings;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * A ping that failed for a reason the mod knows (zrok refused this account, nobody is hosting) shows that reason
 * instead of "Can't connect to server". Minecraft up to 1.20.4: the entry has no status refresh, and its ping
 * task writes the message after the ping fails, so the reason is put back as the entry draws.
 */
@Mixin(ServerSelectionList.OnlineServerEntry.class)
public abstract class OnlineServerEntryMixin {

    @Shadow @Final private ServerData serverData;

    @Inject(method = "render", at = @At("HEAD"))
    private void openziti$pingNote(CallbackInfo ci) {
        ServerPings.applyNote(serverData);
    }
}
