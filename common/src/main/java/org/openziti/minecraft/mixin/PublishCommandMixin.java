package org.openziti.minecraft.mixin;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.commands.PublishCommand;
import org.openziti.minecraft.ZitiMc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * "Local game hosted on port N" is wrong for a world hosted on zrok or OpenZiti: no TCP port is
 * open. Open to LAN and {@code /publish} both take their chat line from here, so it says how
 * friends join instead.
 */
@Mixin(PublishCommand.class)
public abstract class PublishCommandMixin {

    @Inject(method = "getSuccessMessage", at = @At("HEAD"), cancellable = true)
    private static void zitimc$overlayMessage(int port, CallbackInfoReturnable<MutableComponent> cir) {
        String howToJoin = ZitiMc.hostedHowToJoin();
        if (howToJoin != null) cir.setReturnValue(Component.literal(howToJoin));
    }
}
