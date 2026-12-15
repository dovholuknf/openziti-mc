package org.openziti.minecraft.screens;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.util.HttpUtil;
import org.openziti.minecraft.ZitiMc;
import org.openziti.minecraft.compat.ClientUi;
import org.openziti.minecraft.compat.Cycles;
import org.openziti.minecraft.compat.Publish;
import org.openziti.minecraft.compat.Toasts;
import org.openziti.minecraft.compat.TokenBox;
import org.openziti.minecraft.compat.Widgets;
import org.openziti.minecraft.config.ZitiMcConfig;
import org.openziti.minecraft.net.Network;
import org.openziti.minecraft.zrok2.Zrok2Tokens;

import java.nio.file.Path;
import java.util.List;
import java.util.function.Consumer;

/**
 * Minecraft 26.x: "Host World over OpenZiti / zrok", opened from the pause menu of a singleplayer world. Up to 1.21.11
 * the mod adds these rows to vanilla's Open to LAN screen; 26.x reworked that screen in every release (ShareToLanScreen,
 * then MultiplayerOptionsScreen, then WorldOptionsScreen), so here the mod owns the screen and leaves vanilla's alone.
 * OpenZiti asks for an identity file and a service; zrok for a share name and who can join. Start publishes the world
 * through the integrated server, whose listener the mod binds on the chosen network. While the world is published the
 * screen says where, and (26.2+) offers Stop Hosting.
 *
 * <p>Drawing is per Minecraft band (the render signature changed in 26.4): each band's HostWorldScreenImpl
 * overrides it and calls {@link #zitimc$draw}.
 */
public abstract class HostWorldScreen extends Screen {

    private static final int W = 310;

    private final Screen parent;

    // Names kept as on the Open to LAN mixin: the compat probe drives both by these.
    protected Network zitimc$network;
    private IdentityPicker zitimc$identity;
    private String zitimc$service;
    private String zitimc$share;
    private String zitimc$emails;
    private String zitimc$token = "";
    private boolean zitimc$open;

    private int zitimc$dy;
    protected CycleButton<Network> zitimc$networkButton;
    private Button zitimc$choose;
    private EditBox zitimc$serviceBox;
    private EditBox zitimc$shareBox;
    private CycleButton<Boolean> zitimc$openButton;
    private EditBox zitimc$emailsBox;
    private EditBox zitimc$tokenBox;
    private Button zitimc$signup;
    private Button zitimc$start;

    protected HostWorldScreen(Screen parent) {
        super(Component.literal("Host World over OpenZiti / zrok"));
        this.parent = parent;
        ZitiMcConfig cfg = ZitiMc.config();
        Network last = Network.fromId(cfg.lanNetwork);
        zitimc$network = last == Network.OPENZITI ? Network.OPENZITI : Network.ZROK;
        zitimc$identity = new IdentityPicker(cfg.identityPath, () -> {});
        zitimc$service = cfg.serviceName == null ? "" : cfg.serviceName;
        zitimc$share = Zrok2Tokens.name(cfg.zrok2ShareName);
        zitimc$open = cfg.zrok2ShareOpen;
        zitimc$emails = String.join(", ", cfg.zrok2AccessGrants);
    }

    /** The screen for this Minecraft. */
    public static Screen create(Screen parent) {
        return new HostWorldScreenImpl(parent);
    }

    private IntegratedServer server() {
        return minecraft == null ? null : minecraft.getSingleplayerServer();
    }

    private boolean published() {
        IntegratedServer s = server();
        return s != null && s.isPublished();
    }

    @Override
    protected void init() {
        int cx = width / 2;
        int x = cx - 155;
        if (published()) {
            if (Publish.canStop()) {
                addRenderableWidget(Button.builder(Component.literal("Stop Hosting"), b -> zitimc$stop())
                    .bounds(cx - 155, height - 28, 150, 20).build());
                addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, b -> onClose())
                    .bounds(cx + 5, height - 28, 150, 20).build());
            } else {
                addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, b -> onClose())
                    .bounds(cx - 100, height - 28, 200, 20).build());
            }
            return;
        }
        zitimc$networkButton = addRenderableWidget(Cycles.<Network>builder(n -> Component.literal(n.hostLabel), zitimc$network)
            .withValues(Network.OPENZITI, Network.ZROK)
            .create(x, 44, W, 20, Component.literal("Network"), (b, v) -> {
                zitimc$network = v;
                zitimc$layout();
            }));
        zitimc$choose = addRenderableWidget(Button.builder(Component.literal("Choose Identity File..."),
            b -> zitimc$identity.choose()).bounds(x, 0, W, 20).build());
        zitimc$serviceBox = zitimc$box(x, "Service Name", 256, zitimc$service, v -> zitimc$service = v);
        zitimc$shareBox = zitimc$box(x, "Share Name", Zrok2Tokens.MAX_TOKEN, zitimc$share, v -> zitimc$share = v);
        zitimc$openButton = addRenderableWidget(Cycles.<Boolean>builder(
                open -> Component.literal(open ? "Anyone Can Join" : "Only These Emails"), zitimc$open)
            .withValues(false, true)
            .displayOnlyValue()
            .create(x, 0, W, 20, Component.literal("Who Can Join"), (b, v) -> {
                zitimc$open = v;
                zitimc$layout();
            }));
        zitimc$emailsBox = zitimc$box(x, "Friends' zrok account emails", 1024, zitimc$emails, v -> zitimc$emails = v);
        zitimc$emailsBox.setHint(Component.literal("friend@example.com, other@example.com").withStyle(s -> s.withColor(0x707070)));
        zitimc$tokenBox = zitimc$box(new TokenBox(font, x, 0, W, 20, Component.literal("zrok Enable Token")), 128,
            zitimc$token, v -> zitimc$token = v);
        zitimc$tokenBox.setTooltip(Tooltip.create(NetworkScreens.tokenTooltip()));
        zitimc$signup = addRenderableWidget(ZrokSignup.button(x, W, this));
        zitimc$signup.setTooltip(Tooltip.create(Component.literal("Opens " + ZrokSignup.URL + " in your browser.")));
        zitimc$start = addRenderableWidget(Button.builder(Component.empty(), b -> zitimc$pressStart())
            .bounds(cx - 155, height - 28, 150, 20).build());
        addRenderableWidget(Button.builder(CommonComponents.GUI_CANCEL, b -> onClose())
            .bounds(cx + 5, height - 28, 150, 20).build());
        zitimc$layout();
    }

    private EditBox zitimc$box(int x, String narration, int max, String value, Consumer<String> onChange) {
        return zitimc$box(new EditBox(font, x, 0, W, 20, Component.literal(narration)), max, value, onChange);
    }

    private EditBox zitimc$box(EditBox box, int max, String value, Consumer<String> onChange) {
        box.setMaxLength(max);
        box.setValue(value == null ? "" : value);
        box.setResponder(onChange);
        return addRenderableWidget(box);
    }

    private boolean zitimc$needsToken() {
        return !ZitiMc.zrok2Ready();
    }

    private int zitimc$tokenRow() {
        return zitimc$open ? 140 : 166;
    }

    /** y below the last row for the current network, before the shift that keeps it on small windows. */
    private int zitimc$contentBottom() {
        return zitimc$network == Network.OPENZITI ? 196
            : zitimc$tokenRow() - 4 + (zitimc$needsToken() ? 64 : 0);
    }

    protected void zitimc$layout() {
        if (zitimc$networkButton == null) return;
        zitimc$dy = Math.max(-24, Math.min(0, (height - 34) - zitimc$contentBottom()));
        int dy = zitimc$dy;
        zitimc$networkButton.setY(44 + dy);

        boolean ziti = zitimc$network == Network.OPENZITI;
        Widgets.setVisible(zitimc$choose, ziti);
        zitimc$choose.setY(108 + dy);
        Widgets.setVisible(zitimc$serviceBox, ziti);
        zitimc$serviceBox.setY(160 + dy);

        boolean zrok = zitimc$network == Network.ZROK;
        Widgets.setVisible(zitimc$shareBox, zrok);
        zitimc$shareBox.setY(84 + dy);
        Widgets.setVisible(zitimc$openButton, zrok);
        zitimc$openButton.setY(112 + dy);
        Widgets.setVisible(zitimc$emailsBox, zrok && !zitimc$open);
        zitimc$emailsBox.setY(138 + dy);
        Widgets.setVisible(zitimc$tokenBox, zrok && zitimc$needsToken());
        zitimc$tokenBox.setY(zitimc$tokenRow() + 12 + dy);
        // In place of the hint under the token box, as on the Open to LAN screen up to 1.21.11.
        Widgets.setVisible(zitimc$signup, Widgets.visible(zitimc$tokenBox) && ZrokSignup.offered());
        zitimc$signup.setY(zitimc$tokenRow() + 36 + dy);

        zitimc$start.setMessage(Component.literal("Start " + zitimc$network.hostLabel + " World"));
        zitimc$updateStart();
    }

    private void zitimc$updateStart() {
        if (zitimc$start == null) return;
        boolean ok;
        Component why = null;
        if (zitimc$network == Network.OPENZITI) {
            ok = zitimc$identity.ready() && !zitimc$service.isBlank();
            if (!zitimc$identity.ready()) why = Component.literal("Choose an identity file first");
            else if (zitimc$service.isBlank()) why = Component.literal("Enter the service name");
        } else {
            String problem = Zrok2Tokens.problem(zitimc$share);
            boolean tokenOk = !zitimc$needsToken() || !zitimc$token.isBlank();
            ok = problem == null && tokenOk;
            zitimc$shareBox.setTextColor(problem == null ? 0xFFE0E0E0 : IdentityPicker.RED);
            zitimc$shareBox.setTooltip(problem == null ? null : Tooltip.create(Component.literal(problem)));
            if (problem != null) why = Component.literal(problem);
            else if (!tokenOk) why = Component.literal("Enter your zrok enable token");
        }
        ok = ok && server() != null;
        zitimc$start.active = ok;
        zitimc$start.setTooltip(why == null ? null : Tooltip.create(why));
    }

    /** Start: saves the choice, then publishes the world on it (asks first if it remakes the zrok share). */
    protected void zitimc$pressStart() {
        ZitiMcConfig cfg = ZitiMc.config();
        Network n = zitimc$network;
        cfg.lanNetwork = n.id;
        if (n == Network.OPENZITI) {
            cfg.identityPath = zitimc$identity.path();
            cfg.serviceName = zitimc$service.trim();
        } else {
            String name = Zrok2Tokens.name(zitimc$share);
            String before = Zrok2Tokens.name(cfg.zrok2ShareName);
            if (Widgets.visible(zitimc$tokenBox)) ZitiMc.setPendingAccountToken(zitimc$token);
            boolean modeChanged = !name.isEmpty() && name.equals(before) && zitimc$open != cfg.zrok2ShareOpen;
            // A remake approval (here or in Mod Menu) names its share and mode (Zrok2Tokens.remakeKey), and hosting
            // remakes only that pair. It holds for a retry of that pair after a failed start, and the reservation
            // clears it once it succeeds; another share or mode drops it, and a new mode asks again below.
            String key = name.isEmpty() ? "" : Zrok2Tokens.remakeKey(Zrok2Tokens.token(name), zitimc$open);
            boolean sameShare = !name.isEmpty() && name.equals(before);
            // Under the settings lock: a /publish committing an older start's share must not interleave.
            synchronized (ZitiMc.SETTINGS_LOCK) {
                if (!sameShare || modeChanged) cfg.zrok2RemakeShare = false;
                if (!key.equals(cfg.zrok2RemakeConfirmed)) cfg.zrok2RemakeConfirmed = "";
            }
            if (modeChanged && cfg.zrok2RemakeConfirmed.isEmpty()) {
                String token = Zrok2Tokens.token(name);
                Screen self = this;
                ClientUi.setScreen(minecraft, new ConfirmScreen(yes -> {
                    if (yes) {
                        synchronized (ZitiMc.SETTINGS_LOCK) {
                            cfg.zrok2RemakeConfirmed = key;
                            zitimc$saveZrok(cfg, name);
                        }
                        zitimc$publish(n);
                    } else {
                        ClientUi.setScreen(minecraft, self);
                    }
                }, Component.translatable("text.openziti.zrok2.confirmMode.title"),
                    Component.translatable(zitimc$open
                        ? "text.openziti.zrok2.confirmMode.open" : "text.openziti.zrok2.confirmMode.closed", token)));
                return;
            }
            zitimc$saveZrok(cfg, name);
        }
        zitimc$publish(n);
    }

    private void zitimc$saveZrok(ZitiMcConfig cfg, String name) {
        synchronized (ZitiMc.SETTINGS_LOCK) {
            cfg.zrok2ShareName = name;
            cfg.zrok2ShareOpen = zitimc$open;
            cfg.zrok2AccessGrants = NetworkScreens.emails(zitimc$emails);
        }
    }

    private void zitimc$publish(Network n) {
        ZitiMc.saveConfig();
        IntegratedServer server = server();
        if (server == null) return;
        ZitiMc.setLanHost(n);
        // The port only matters to vanilla's TCP listener, which the mod closes once its own is bound.
        int port = HttpUtil.getAvailablePort();
        boolean ok = Publish.publish(server, port);
        ZitiMc.LOG.info("Host World: publishing on {} answered {}", n.hostLabel, ok);
        if (!ok) {
            // A listener this call bound was closed when vanilla refused it (ZitiMc.publishReturned), which also put
            // back what 26.1 leaves marked published. Nothing else is touched: a /publish that won keeps its listener.
            ZitiMc.setLanHost(null);
            Toasts.show(minecraft, Component.literal(n.hostLabel + " hosting failed"),
                Component.literal(ZitiMc.zrok2Error() != null ? ZitiMc.zrok2Error() : "See the chat or the log"));
        }
        ClientUi.setScreen(minecraft, null);
    }

    private void zitimc$stop() {
        IntegratedServer server = server();
        if (server != null) Publish.stop(server);
        ClientUi.setScreen(minecraft, create(parent));
    }

    @Override
    public void onClose() {
        ClientUi.setScreen(minecraft, parent);
    }

    @Override
    public void onFilesDrop(List<Path> paths) {
        if (zitimc$network == Network.OPENZITI && !published()) zitimc$identity.drop(paths);
    }

    /** Draws everything but the widgets, after the screen (background, widgets) has drawn itself. */
    protected void zitimc$draw(GuiGraphicsExtractor g) {
        int cx = width / 2;
        int x = cx - 155;
        if (published()) {
            g.centeredText(font, Component.literal("Hosting This World"), cx, 20, IdentityPicker.WHITE);
            String share = ZitiMc.zrok2HostedShare();
            if (share != null) {
                g.centeredText(font, "On zrok as share " + share, cx, 60, IdentityPicker.WHITE);
                g.centeredText(font, "Friends add a server with Network: zrok and Share Name: " + Zrok2Tokens.name(share),
                    cx, 76, IdentityPicker.YELLOW);
            } else {
                g.centeredText(font, "This world is open to other players.", cx, 60, IdentityPicker.WHITE);
            }
            if (!Publish.canStop()) {
                g.centeredText(font, "It stays open until you leave the world.", cx, 92, IdentityPicker.GRAY);
            }
            return;
        }
        zitimc$updateStart();
        int dy = zitimc$dy;
        g.centeredText(font, title, cx, 20 + dy, IdentityPicker.WHITE);
        if (zitimc$network == Network.OPENZITI) {
            g.text(font, "Identity File", x, 72 + dy, IdentityPicker.GRAY);
            zitimc$identity.render(g, font, x, 84 + dy, W);
            g.centeredText(font, "or drop the file on this window", cx, 132 + dy, IdentityPicker.GRAY);
            g.text(font, "Service Name", x, 148 + dy, IdentityPicker.GRAY);
            if (!zitimc$service.isBlank()) {
                g.centeredText(font, "Friends join with: " + zitimc$service.trim(), cx, 186 + dy, IdentityPicker.YELLOW);
            }
        } else {
            g.text(font, "Share Name", x, 72 + dy, IdentityPicker.GRAY);
            if (Widgets.visible(zitimc$tokenBox)) {
                int row = zitimc$tokenRow() + dy;
                g.text(font, "zrok Enable Token", x, row, IdentityPicker.GRAY);
                if (!Widgets.visible(zitimc$signup)) {
                    g.text(font, "From your account page at zrok.io", x, row + 38, IdentityPicker.GRAY);
                }
            }
        }
    }
}
