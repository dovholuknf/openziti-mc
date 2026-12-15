package org.openziti.minecraft.shots.mixin;

import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Harness only: entering a world must not capture the mouse of whoever is using the machine. */
@Mixin(MouseHandler.class)
public abstract class MouseHandlerMixin {

    @Inject(method = "grabMouse", at = @At("HEAD"), cancellable = true)
    private void openzitiShots$noGrab(CallbackInfo ci) {
        if (System.getProperty("openziti.shots") != null) ci.cancel();
    }
}
