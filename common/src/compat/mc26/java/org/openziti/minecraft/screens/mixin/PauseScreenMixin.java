package org.openziti.minecraft.screens.mixin;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.network.chat.Component;
import org.openziti.minecraft.ZitiMc;
import org.openziti.minecraft.compat.ClientUi;
import org.openziti.minecraft.net.ConnectionInfo;
import org.openziti.minecraft.screens.FocusableLabel;
import org.openziti.minecraft.screens.HostWorldScreen;
import org.openziti.minecraft.screens.PlayChannel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Minecraft 26.x pause menu:
 * <ul>
 *   <li>a "Host on OpenZiti / zrok..." button on a singleplayer world, which opens the mod's {@link HostWorldScreen}
 *       (vanilla's own LAN screen is left as it is);</li>
 *   <li>under the title, which network carries the game ("Connected over zrok: share ozmc-..." or "Hosting over
 *       OpenZiti: service ..."), nothing for plain TCP and single player;</li>
 *   <li>a Reconnect button in the top left corner while connected to a server through OpenZiti or zrok. It leaves the
 *       world, then joins the same server entry again, so a new circuit can pick a different router.</li>
 * </ul>
 * 26.4 has no {@code disconnectButton} field, so Reconnect calls {@code Minecraft.disconnectFromWorld} (what vanilla's
 * Disconnect ends in on every 26.x) instead of pressing vanilla's button as the common copy does.
 */
@Mixin(PauseScreen.class)
public abstract class PauseScreenMixin extends Screen {

    protected PauseScreenMixin(Component title) {
        super(title);
    }

    @Inject(method = "init", at = @At("TAIL"))
    private void zitimc$hostButton(CallbackInfo ci) {
        if (!((PauseScreen) (Object) this).showsPauseMenu()) return;
        if (minecraft == null || !minecraft.hasSingleplayerServer()) return;
        Screen self = this;
        addRenderableWidget(Button.builder(Component.literal("Host on OpenZiti / zrok..."),
                b -> ClientUi.setScreen(minecraft, HostWorldScreen.create(self)))
            .bounds(6, height - 26, 160, 20).build());
    }

    @Inject(method = "init", at = @At("TAIL"))
    private void openziti$networkLine(CallbackInfo ci) {
        ConnectionInfo.Carrier carrier = ConnectionInfo.carrier(PlayChannel.current());
        if (carrier == null) return;
        String label = (carrier.hosting() ? "Hosting over " : "Connected over ") + carrier.label() + ": ";
        String what = carrier.what();
        // A long share or service name on a narrow window: cut it with "..." and show it whole in a tooltip.
        int room = this.width - 8 - this.font.width(label);
        boolean cut = this.font.width(what) > room;
        if (cut) what = this.font.plainSubstrByWidth(what, Math.max(0, room - this.font.width("..."))) + "...";
        Component line = Component.literal(label).withStyle(ChatFormatting.GRAY)
            .append(Component.literal(what).withStyle(ChatFormatting.WHITE));
        int w = this.font.width(line);
        // Vanilla's title is a StringWidget at y 40 (10 without the menu), 9 high, as on earlier versions.
        int y = (((PauseScreen) (Object) this).showsPauseMenu() ? 40 : 10) + 12;
        int x = Math.max(0, (this.width - w) / 2);
        StringWidget widget = cut ? new FocusableLabel(x, y, w, 9, line, this.font)
            : new StringWidget(x, y, w, 9, line, this.font);
        // Cut: the whole name on hover, and on Tab focus.
        if (cut) widget.setTooltip(Tooltip.create(Component.literal(carrier.what())));
        this.addRenderableWidget(widget);
    }

    @Inject(method = "init", at = @At("TAIL"))
    private void openziti$reconnectButton(CallbackInfo ci) {
        if (!ConnectionInfo.clientConnected(PlayChannel.current()) || this.minecraft == null
            || this.minecraft.getCurrentServer() == null) {
            return;
        }
        Button reconnect = Button.builder(Component.literal("Reconnect"), b -> openziti$reconnect())
            .bounds(5, 5, 80, 20).build();
        reconnect.setTooltip(Tooltip.create(
            Component.literal("Disconnect and join this server again over a new Ziti circuit")));
        this.addRenderableWidget(reconnect);
    }

    @Unique
    private void openziti$reconnect() {
        Minecraft mc = this.minecraft;
        if (mc == null) return;
        ServerData data = mc.getCurrentServer();
        if (data == null) return;
        ZitiMc.LOG.info("Reconnect: dropping the Ziti connection to '{}' and dialing again", data.ip);
        mc.disconnectFromWorld(ClientLevel.DEFAULT_QUIT_MESSAGE);
        JoinMultiplayerScreen join = new JoinMultiplayerScreen(new TitleScreen());
        ClientUi.setScreen(mc, join);
        join.join(data);
    }
}
