package org.openziti.minecraft.mixin;

import io.netty.channel.Channel;
import io.netty.channel.ChannelConfig;
import io.netty.channel.DefaultChannelConfig;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Gives each Ziti Netty channel one config, so {@code setAutoRead(false)} holds.
 *
 * <p>The SDK's {@code ZitiChannel} and {@code ZitiServerChannel} (0.28.x and 0.36.x alike) answer {@code config()}
 * with a new {@code DefaultChannelConfig} on every call, so whatever is set on it is lost. Minecraft 1.20.5 and later
 * turn autoRead off at each protocol change (login to configuration, configuration to play) and let a
 * {@code FlowControlHandler} hold the packets behind the change until the new protocol is set up. With autoRead
 * stuck on, the next packet reached a pipeline with no protocol: "Pipeline has no inbound protocol configured", the
 * connection closed, and the player saw "Disconnected". A fast router made it likely; zrok's latency hid it.
 */
@Mixin(targets = {"org.openziti.netty.ZitiChannel", "org.openziti.netty.ZitiServerChannel"}, remap = false)
public abstract class ZitiChannelConfigMixin {

    @Unique
    private volatile ChannelConfig zitimc$config;

    @Inject(method = "config", at = @At("HEAD"), cancellable = true)
    private void zitimc$oneConfig(CallbackInfoReturnable<ChannelConfig> cir) {
        ChannelConfig c = zitimc$config;
        if (c == null) {
            synchronized (this) {
                c = zitimc$config;
                if (c == null) {
                    c = new DefaultChannelConfig((Channel) (Object) this);
                    zitimc$config = c;
                }
            }
        }
        cir.setReturnValue(c);
    }
}
