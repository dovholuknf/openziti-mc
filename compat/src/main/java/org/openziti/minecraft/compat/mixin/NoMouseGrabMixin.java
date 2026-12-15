package org.openziti.minecraft.compat.mixin;

import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Test client only: never capture the cursor, so a running check cannot take the desktop's mouse. */
@Mixin(MouseHandler.class)
public abstract class NoMouseGrabMixin {
    @Inject(method = "grabMouse", at = @At("HEAD"), cancellable = true, require = 0)
    private void compat$noGrab(CallbackInfo ci) {
        ci.cancel();
    }
}
