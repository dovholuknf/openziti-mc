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
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.network.chat.Component;
import org.openziti.minecraft.ZitiMc;
import org.openziti.minecraft.net.ConnectionInfo;
import org.openziti.minecraft.screens.FocusableLabel;
import org.openziti.minecraft.screens.PlayChannel;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Pause menu: under the title, which network carries the game ("Connected over zrok: share ozmc-..." or "Hosting over
 * OpenZiti: service ..."), nothing for plain TCP and single player. And a Reconnect button, in the top left corner,
 * while connected to a server through OpenZiti or zrok. It presses vanilla's own Disconnect button, then joins the
 * same server entry again, so a new circuit can pick a different router.
 */
@Mixin(PauseScreen.class)
public abstract class PauseScreenMixin extends Screen {

    @Shadow private Button disconnectButton;
    @Shadow @Final private boolean showPauseMenu;

    protected PauseScreenMixin(Component title) {
        super(title);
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
        // Vanilla's title is a StringWidget at y 40 (10 without the menu), 9 high; the first button starts at least
        // 50 below the top of the button grid, so this fits above it even on the smallest window.
        int y = (this.showPauseMenu ? 40 : 10) + 12;
        // The 1.20 StringWidget centers its text in its width and later ones draw it from x, so size it to the text.
        int x = Math.max(0, (this.width - w) / 2);
        StringWidget widget = cut ? new FocusableLabel(x, y, w, 9, line, this.font)
            : new StringWidget(x, y, w, 9, line, this.font);
        // Cut: the whole name on hover, and on Tab focus.
        if (cut) widget.setTooltip(Tooltip.create(Component.literal(carrier.what())));
        this.addRenderableWidget(widget);
    }

    @Inject(method = "init", at = @At("TAIL"))
    private void openziti$reconnectButton(CallbackInfo ci) {
        if (!ConnectionInfo.clientConnected(PlayChannel.current()) || this.minecraft == null || this.minecraft.getCurrentServer() == null) {
            return;
        }
        Button reconnect = Button.builder(Component.literal("Reconnect"), b -> openziti$reconnect())
            .bounds(5, 5, 80, 20)
            .tooltip(Tooltip.create(Component.literal("Disconnect and join this server again over a new Ziti circuit")))
            .build();
        this.addRenderableWidget(reconnect);
    }

    @Unique
    private void openziti$reconnect() {
        Minecraft mc = this.minecraft;
        ServerData data = mc.getCurrentServer();
        if (data == null || this.disconnectButton == null) return;
        ZitiMc.LOG.info("Reconnect: dropping the Ziti connection to '{}' and dialing again", data.ip);
        // Vanilla's Disconnect: leaves the world and shows its own screen, which is replaced just below.
        ((ButtonAccessor) this.disconnectButton).openziti$onPress().onPress(this.disconnectButton);
        JoinMultiplayerScreen join = new JoinMultiplayerScreen(new TitleScreen());
        mc.setScreen(join);
        ((JoinMultiplayerScreenAccessor) join).openziti$join(data);
    }
}
