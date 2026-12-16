package org.openziti.minecraft.mixin;

import org.openziti.minecraft.ZitiMc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * e4mc opens every server it sees (Open to LAN, and dedicated servers too) to the whole Internet through its relay,
 * from the TAIL of the same listener method this mod binds its Ziti listener in. With both installed, a world hosted
 * on zrok or OpenZiti was also public on an e4mc.link domain, which undoes the overlay-only hosting. While this mod
 * hosts on the overlay, e4mc's session is not started (and is marked stopped, so its /e4mc commands and status see a
 * stopped session). Hosting on the Internet leaves e4mc alone.
 *
 * <p>{@code @Pseudo}, and added by {@link org.openziti.minecraft.OptionalMixinsPlugin} only when e4mc is installed.
 */
@Pseudo
@Mixin(targets = "link.e4mc.QuiclimeSession", remap = false)
public abstract class E4mcSessionMixin {

    @Inject(method = "startAsync", at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private void zitimc$skipWhileHostingOnOverlay(CallbackInfo ci) {
        if (!ZitiMc.hostingOnOverlay()) return;
        ZitiMc.LOG.info("e4mc is installed: not opening this server on e4mc, since it is hosted on zrok/OpenZiti only");
        ci.cancel();
        try {
            getClass().getMethod("stop").invoke(this);
        } catch (Exception | LinkageError t) {
            ZitiMc.LOG.debug("Could not mark the e4mc session stopped: {}", t.toString());
        }
    }
}
