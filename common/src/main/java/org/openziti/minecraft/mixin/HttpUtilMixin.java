package org.openziti.minecraft.mixin;

import net.minecraft.util.HttpUtil;
import org.openziti.minecraft.ZitiMc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Vanilla picks the LAN port by opening a ServerSocket on every interface, which makes Windows ask whether Java may
 * accept network connections. A world hosted on zrok or OpenZiti listens on no TCP port, so {@code /publish} skips the
 * probe and publishes on port 0, a value nothing binds. Open to LAN does the same in ShareToLanScreenMixin.
 */
@Mixin(HttpUtil.class)
public abstract class HttpUtilMixin {

    @Inject(method = "getAvailablePort", at = @At("HEAD"), cancellable = true)
    private static void zitimc$noProbeOnOverlay(CallbackInfoReturnable<Integer> cir) {
        if (ZitiMc.overlayPublishPlanned()) cir.setReturnValue(0);
    }
}
