package org.openziti.minecraft.screens.mixin;

import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.players.PlayerList;
import org.openziti.minecraft.ZitiMc;
import org.openziti.minecraft.net.ListenerChildren;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Minecraft 26.x: the last step of a join. A peer of a listener that Stop Hosting is closing is refused here, on the
 * server thread, instead of being placed in a world that is no longer open (ListenerChildren). Players of any other
 * listener, and the host's own, are placed as usual.
 */
@Mixin(PlayerList.class)
public abstract class PlayerListAdmitMixin {
    @Inject(method = "placeNewPlayer", at = @At("HEAD"), cancellable = true)
    private void zitimc$refuseAfterStop(Connection connection, ServerPlayer player, CommonListenerCookie cookie,
                                        CallbackInfo ci) {
        if (ListenerChildren.admits(((ConnectionAccessor) connection).openziti$channel())) return;
        ZitiMc.LOG.info("Refused a join that finished after this world stopped hosting");
        connection.disconnect(Component.literal("This world is no longer open to friends"));
        ci.cancel();
    }
}
