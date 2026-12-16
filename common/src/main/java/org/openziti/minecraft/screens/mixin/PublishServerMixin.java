package org.openziti.minecraft.screens.mixin;

import org.openziti.minecraft.PublishTracker;
import net.minecraft.client.server.IntegratedServer;
import org.openziti.minecraft.ZitiMc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Tells the mod what publishServer answered, on whichever thread published (the client thread for Open to LAN, the
 * server thread for {@code /publish}). A Ziti listener bound inside it waits for this before it announces the world or
 * undoes the publish, and is closed when vanilla refused the publish after the bind (the LAN pinger failed).
 * Up to 26.1 there is one publishServer(GameType, boolean, int); 26.2 and later use PublishServerScopeMixin.
 */
@Mixin(IntegratedServer.class)
public abstract class PublishServerMixin {
    @Inject(method = "publishServer", at = @At("HEAD"), cancellable = true)
    private void zitimc$publishing(CallbackInfoReturnable<Boolean> cir) {
        // One publish at a time, and none on a world already published: answered false without running.
        if (!PublishTracker.publishStarting((IntegratedServer) (Object) this)) cir.setReturnValue(false);
    }

    @Inject(method = "publishServer", at = @At("RETURN"))
    private void zitimc$published(CallbackInfoReturnable<Boolean> cir) {
        PublishTracker.publishReturned((IntegratedServer) (Object) this, cir.getReturnValueZ());
    }
}
