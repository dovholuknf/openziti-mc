package org.openziti.minecraft.screens.mixin;

import org.openziti.minecraft.PublishTracker;
import net.minecraft.client.server.IntegratedServer;
import org.openziti.minecraft.ZitiMc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * PublishServerMixin for 26.2 and later, where every publishServer overload ends in publishServer(scope, port), the
 * one that binds.
 */
@Mixin(IntegratedServer.class)
public abstract class PublishServerScopeMixin {
    @Inject(method = "publishServer(Lnet/minecraft/server/MinecraftServer$MultiplayerScope;I)Z", at = @At("HEAD"), cancellable = true)
    private void zitimc$publishing(CallbackInfoReturnable<Boolean> cir) {
        // One publish at a time, and none on a world already published: answered false without running.
        if (!PublishTracker.publishStarting((IntegratedServer) (Object) this)) cir.setReturnValue(false);
    }

    @Inject(method = "publishServer(Lnet/minecraft/server/MinecraftServer$MultiplayerScope;I)Z", at = @At("RETURN"))
    private void zitimc$published(CallbackInfoReturnable<Boolean> cir) {
        PublishTracker.publishReturned((IntegratedServer) (Object) this, cir.getReturnValueZ());
    }
}
