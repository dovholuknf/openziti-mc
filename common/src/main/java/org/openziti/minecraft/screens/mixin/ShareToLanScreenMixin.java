package org.openziti.minecraft.screens.mixin;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.ShareToLanScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import org.openziti.minecraft.compat.Gfx;
import org.openziti.minecraft.ZitiMc;
import org.openziti.minecraft.compat.TokenBox;
import org.openziti.minecraft.compat.Cycles;
import org.openziti.minecraft.config.ZitiMcConfig;
import org.openziti.minecraft.net.Network;
import org.openziti.minecraft.screens.IdentityPicker;
import org.openziti.minecraft.screens.NetworkScreens;
import org.openziti.minecraft.screens.Ui;
import org.openziti.minecraft.screens.ZrokSignup;
import org.openziti.minecraft.zrok2.Zrok2Tokens;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

/**
 * Open to LAN: adds {@code Network: LAN | OpenZiti | zrok} under Game Mode / Allow Commands.
 * LAN is the vanilla screen. OpenZiti asks for an identity file and a service. zrok asks for a
 * share name and who can join. The vanilla Start button is kept hidden and pressed by ours
 * once the choice is saved.
 *
 * <p>Layout: each field has its label on its left ({@link #LABEL_W}), so every network fits a
 * 240-high screen (GUI scale 3 in a 1280x720 window) between the title and the buttons. The
 * rows are centred in the space above the buttons; a short screen drops the subtitle and
 * uses smaller gaps.
 */
@Mixin(ShareToLanScreen.class)
public abstract class ShareToLanScreenMixin extends Screen {

    @Shadow private EditBox portEdit;
    @Shadow @Final private static Component INFO_TEXT;
    @Shadow @Final private static Component PORT_INFO_TEXT;

    @Unique private static final int W = 310;
    /** Width of the label column left of a field. */
    @Unique private static final int LABEL_W = 100;
    /** Width of a field right of its label. */
    @Unique private static final int FIELD_W = W - LABEL_W;

    @Unique private Network zitimc$network;
    @Unique private IdentityPicker zitimc$identity;
    @Unique private String zitimc$service;
    @Unique private String zitimc$share;
    @Unique private String zitimc$emails;
    @Unique private String zitimc$token = "";
    @Unique private boolean zitimc$open;
    /** True while hosting is being prepared off the render thread; Start waits for it. */
    @Unique private boolean zitimc$preparing;
    /** The start being prepared; given up if the player leaves the screen first. */
    @Unique private ZitiMc.HostRequest zitimc$request;

    /** y of the title, the hint under the share or service, and the drop hint, set by the layout. */
    @Unique private int zitimc$titleY;
    @Unique private int zitimc$infoY = -1;
    @Unique private int zitimc$identityHintY;
    @Unique private int zitimc$friendsHintY;
    @Unique private int zitimc$tokenHintY;
    @Unique private Button zitimc$vanillaStart;
    @Unique private Button zitimc$start;
    @Unique private CycleButton<Network> zitimc$networkButton;
    @Unique private Button zitimc$choose;
    @Unique private EditBox zitimc$serviceBox;
    @Unique private EditBox zitimc$shareBox;
    @Unique private CycleButton<Boolean> zitimc$openButton;
    @Unique private EditBox zitimc$emailsBox;
    @Unique private EditBox zitimc$tokenBox;
    @Unique private Button zitimc$signup;
    @Unique private final List<AbstractWidget> zitimc$top = new ArrayList<>();

    protected ShareToLanScreenMixin(Component title) {
        super(title);
    }

    @Inject(method = "init", at = @At("TAIL"))
    private void zitimc$init(CallbackInfo ci) {
        ZitiMcConfig cfg = ZitiMc.config();
        if (zitimc$network == null) {
            Network last = Network.fromId(cfg.lanNetwork);
            zitimc$network = last == null ? Network.INTERNET : last;
            zitimc$identity = new IdentityPicker(cfg.identityPath, () -> {});
            zitimc$service = cfg.serviceName;
            zitimc$share = Zrok2Tokens.name(cfg.zrok2ShareName);
            // Show the name a new share gets before Start, so the host can pass it on or change it.
            if (zitimc$share.isEmpty()) zitimc$share = Zrok2Tokens.randomName();
            zitimc$open = cfg.zrok2ShareOpen;
            zitimc$emails = String.join(", ", cfg.zrok2AccessGrants);
        }

        zitimc$top.clear();
        zitimc$vanillaStart = null;
        for (GuiEventListener l : children()) {
            if (l instanceof Button b && b.getMessage().getContents() instanceof TranslatableContents tc
                    && "lanServer.start".equals(tc.getKey())) {
                zitimc$vanillaStart = b;
            } else if (l instanceof AbstractWidget w && w.getY() == 100) {
                zitimc$top.add(w);
            }
        }
        if (zitimc$vanillaStart != null) zitimc$vanillaStart.visible = false;

        int x = width / 2 - 155;
        int fx = x + LABEL_W;
        zitimc$networkButton = addRenderableWidget(Cycles.<Network>builder(n -> Component.literal(n.hostLabel), zitimc$network)
            .withValues(Network.values())
            .create(x, 130, W, 20, Component.literal("Network"), (b, v) -> {
                zitimc$network = v;
                zitimc$layout();
            }));
        zitimc$networkButton.setTooltip(Tooltip.create(Component.literal(
            "LAN: players on your network join by address, as in vanilla.\n"
                + "OpenZiti: friends with an identity for your service join over your OpenZiti network.\n"
                + "zrok: friends with a zrok account join your private share. No port forwarding.")));
        zitimc$choose = addRenderableWidget(Button.builder(Component.literal("Choose Identity File..."),
            b -> zitimc$identity.choose()).bounds(fx, 0, FIELD_W, 20).build());
        zitimc$serviceBox = zitimc$box(fx, FIELD_W, "Service Name", 256, zitimc$service, v -> zitimc$service = v);
        zitimc$serviceBox.setTooltip(Tooltip.create(Component.literal(
            "The OpenZiti service this world binds. Your identity needs Bind access to it.")));
        zitimc$shareBox = zitimc$box(fx, FIELD_W, "Share Name", Zrok2Tokens.MAX_TOKEN, zitimc$share, v -> zitimc$share = v);
        zitimc$openButton = addRenderableWidget(Cycles.<Boolean>builder(
                open -> Component.literal(open ? "Any zrok Account" : "Closed"), zitimc$open)
            .withValues(false, true)
            .displayOnlyValue()
            .create(fx, 0, FIELD_W, 20, Component.literal("Who Can Join"), (b, v) -> {
                zitimc$open = v;
                zitimc$layout();
            }));
        zitimc$openButton.setTooltip(Tooltip.create(Component.literal(
            "Closed: your zrok account and the accounts given access. The emails below are the access the mod"
                + " gives; access added with the zrok CLI or web console stays.\n"
                + "Any zrok Account: any zrok account that knows the share name.")));
        zitimc$emailsBox = zitimc$box(fx, FIELD_W, "Friends' zrok account emails", 1024, zitimc$emails, v -> zitimc$emails = v);
        zitimc$emailsBox.setHint(Ui.colored("alex@example.com, sam@...", 0x707070));
        zitimc$emailsBox.setTooltip(Tooltip.create(Component.literal(
            "The zrok account emails of the friends who can join, separated by commas.")));
        zitimc$tokenBox = zitimc$box(new TokenBox(font, fx, 0, FIELD_W, 20, Component.literal("zrok Enable Token")), 128,
            zitimc$token, v -> zitimc$token = v);
        zitimc$tokenBox.setTooltip(Tooltip.create(NetworkScreens.tokenTooltip()));
        zitimc$signup = addRenderableWidget(ZrokSignup.button(fx, FIELD_W, this));
        zitimc$signup.setTooltip(Tooltip.create(Component.literal("Opens " + ZrokSignup.URL + " in your browser.")));
        zitimc$start = addRenderableWidget(Button.builder(Component.empty(), b -> zitimc$pressStart())
            .bounds(width / 2 - 155, height - 28, 150, 20).build());
        zitimc$titleY = 50;
        zitimc$layout();
    }

    @Unique
    private EditBox zitimc$box(int x, int w, String narration, int max, String value,
                               java.util.function.Consumer<String> onChange) {
        return zitimc$box(new EditBox(font, x, 0, w, 20, Component.literal(narration)), max, value, onChange);
    }

    @Unique
    private EditBox zitimc$box(EditBox box, int max, String value, java.util.function.Consumer<String> onChange) {
        box.setMaxLength(max);
        box.setValue(value == null ? "" : value);
        box.setResponder(onChange);
        return addRenderableWidget(box);
    }

    @Unique
    private boolean zitimc$needsToken() {
        return !ZitiMc.zrok2Ready();
    }

    /** Height of the rows under the Network button, for the current network. */
    @Unique
    private int zitimc$sectionHeight() {
        int row = Ui.ROW + Ui.GAP;
        return switch (zitimc$network) {
            case INTERNET -> Ui.ROW;
            case OPENZITI -> row + Ui.LINE + Ui.GAP + row + Ui.LINE;
            case ZROK -> row + Ui.LINE + Ui.GAP + Ui.ROW + (zitimc$open ? 0 : row)
                + (zitimc$needsToken() ? row + (ZrokSignup.offered() ? Ui.ROW : Ui.LINE) : 0);
        };
    }

    @Unique
    private void zitimc$layout() {
        // Title, subtitle, Game Mode / Allow Commands, Network, then the network's rows, centred
        // above the buttons. A short screen loses the subtitle and the larger gaps first.
        int bottom = height - 32;
        int section = zitimc$sectionHeight();
        int roomy = 9 + 6 + 9 + 12 + Ui.ROW + Ui.GAP + Ui.ROW + 12 + section;
        int compact = 9 + 6 + Ui.ROW + Ui.GAP + Ui.ROW + 6 + section;
        boolean room = roomy + 16 <= bottom;
        int total = room ? roomy : compact;
        int y = Math.max(4, Math.min(room ? 40 : 8, (bottom - total) / 2));

        zitimc$titleY = y;
        y += 9 + 6;
        if (room) {
            zitimc$infoY = y;
            y += 9 + 12;
        } else {
            zitimc$infoY = -1;
        }
        for (AbstractWidget w : zitimc$top) w.setY(y);
        y += Ui.ROW + Ui.GAP;
        zitimc$networkButton.setY(y);
        y += Ui.ROW + (room ? 12 : 6);

        Network n = zitimc$network;
        int fx = width / 2 - 155 + LABEL_W;
        portEdit.visible = n == Network.INTERNET;
        portEdit.setX(fx);
        portEdit.setWidth(FIELD_W);
        portEdit.setY(y);

        boolean oz = n == Network.OPENZITI;
        zitimc$choose.visible = oz;
        zitimc$serviceBox.visible = oz;
        boolean zrok = n == Network.ZROK;
        zitimc$shareBox.visible = zrok;
        zitimc$openButton.visible = zrok;
        zitimc$emailsBox.visible = zrok && !zitimc$open;
        zitimc$tokenBox.visible = zrok && zitimc$needsToken();
        zitimc$signup.visible = zitimc$tokenBox.visible && ZrokSignup.offered();
        if (oz) {
            zitimc$choose.setY(y);
            zitimc$identityHintY = y + Ui.ROW + 2;
            y += Ui.ROW + Ui.GAP + Ui.LINE + Ui.GAP;
            zitimc$serviceBox.setY(y);
            zitimc$friendsHintY = y + Ui.ROW + 2;
        } else if (zrok) {
            zitimc$shareBox.setY(y);
            zitimc$friendsHintY = y + Ui.ROW + 2;
            y += Ui.ROW + Ui.GAP + Ui.LINE + Ui.GAP;
            zitimc$openButton.setY(y);
            y += Ui.ROW + Ui.GAP;
            if (zitimc$emailsBox.visible) {
                zitimc$emailsBox.setY(y);
                y += Ui.ROW + Ui.GAP;
            }
            zitimc$tokenBox.setY(y);
            zitimc$tokenHintY = y + Ui.ROW + 2;
            zitimc$signup.setY(y + Ui.ROW + Ui.GAP);
        }

        zitimc$start.setMessage(n == Network.INTERNET
            ? Component.translatable("lanServer.start")
            : Component.literal("Start " + n.hostLabel + " World"));
        zitimc$updateStart();
    }

    @Unique
    private void zitimc$updateStart() {
        if (zitimc$preparing) {
            zitimc$start.active = false;
            zitimc$start.setMessage(Component.literal("Preparing " + zitimc$network.hostLabel + "..."));
            zitimc$start.setTooltip(null);
            return;
        }
        boolean ok;
        Component why = null;
        switch (zitimc$network) {
            case INTERNET -> ok = zitimc$vanillaStart == null || zitimc$vanillaStart.active;
            case OPENZITI -> {
                ok = zitimc$identity.ready() && !zitimc$service.isBlank();
                if (!zitimc$identity.ready()) why = Component.literal(zitimc$identity.error() != null
                ? zitimc$identity.error() : "Choose an identity file first");
                else if (zitimc$service.isBlank()) why = Component.literal("Enter the service name");
                zitimc$choose.setMessage(zitimc$identity.buttonLabel(font, FIELD_W - 10));
                zitimc$choose.setTooltip(Tooltip.create(zitimc$identity.tooltip()));
            }
            default -> {
                String problem = Zrok2Tokens.problem(zitimc$share);
                boolean tokenOk = !zitimc$needsToken() || !zitimc$token.isBlank();
                ok = problem == null && tokenOk;
                zitimc$shareBox.setTextColor(problem == null ? Ui.TEXT : Ui.RED);
                zitimc$shareBox.setTooltip(problem == null ? null : Tooltip.create(Component.literal(problem)));
                if (problem != null) why = Component.literal(problem);
                else if (!tokenOk) why = Component.literal("Enter your zrok enable token");
            }
        }
        zitimc$start.active = ok;
        zitimc$start.setTooltip(why == null ? null : Tooltip.create(why));
    }

    @Unique
    private void zitimc$pressStart() {
        ZitiMcConfig cfg = ZitiMc.config();
        Network n = zitimc$network;
        cfg.lanNetwork = n.id;
        if (n == Network.OPENZITI) {
            cfg.identityPath = zitimc$identity.path();
            cfg.serviceName = zitimc$service.trim();
        } else if (n == Network.ZROK) {
            String name = Zrok2Tokens.name(zitimc$share);
            String before = Zrok2Tokens.name(cfg.zrok2ShareName);
            if (zitimc$tokenBox.visible) ZitiMc.setPendingAccountToken(zitimc$token);
            boolean modeChanged = !name.isEmpty() && name.equals(before) && zitimc$open != cfg.zrok2ShareOpen;
            if (modeChanged) {
                String token = Zrok2Tokens.token(name);
                boolean open = zitimc$open;
                Screen self = this;
                minecraft.setScreen(NetworkScreens.confirmModeScreen(yes -> {
                    if (yes) {
                        synchronized (ZitiMc.SETTINGS_LOCK) {
                            zitimc$saveZrok(cfg, name);
                            cfg.zrok2RemakeConfirmed = Zrok2Tokens.remakeKey(token, open);
                        }
                        minecraft.setScreen(self);
                        zitimc$publish(n);
                    } else {
                        minecraft.setScreen(self);
                    }
                }, open, token));
                return;
            }
            zitimc$saveZrok(cfg, name);
        }
        zitimc$publish(n);
    }

    @Unique
    private void zitimc$saveZrok(ZitiMcConfig cfg, String name) {
        // Under the settings lock: a /publish committing an older start's share must see all of this or none.
        synchronized (ZitiMc.SETTINGS_LOCK) {
            // A remake agreed for one share or mode never applies to another.
            if (!name.equals(Zrok2Tokens.name(cfg.zrok2ShareName)) || zitimc$open == cfg.zrok2ShareOpen) {
                cfg.zrok2RemakeShare = false;
            }
            // An approval names its share and mode (Zrok2Tokens.remakeKey), so it holds for a retry of that
            // pair after a failed start, when the config already has the new mode; a successful
            // reservation clears it (ZitiMc.commitLocked).
            String key = name.isEmpty() ? "" : Zrok2Tokens.remakeKey(Zrok2Tokens.token(name), zitimc$open);
            if (!key.equals(cfg.zrok2RemakeConfirmed)) cfg.zrok2RemakeConfirmed = "";
            cfg.zrok2ShareName = name;
            cfg.zrok2ShareOpen = zitimc$open;
            cfg.zrok2AccessGrants = NetworkScreens.emails(zitimc$emails);
        }
    }

    @Unique
    private void zitimc$publish(Network n) {
        ZitiMc.saveConfig();
        if (n == Network.INTERNET) {
            ZitiMc.setLanHost(n);
            zitimc$pressVanillaStart();
            return;
        }
        // The port only matters for LAN; the mod binds the overlay instead of it.
        portEdit.setValue("");
        // Vanilla starts the listener on the render thread. The REST calls and the context load
        // run here first, so the game keeps drawing; only the bind is left for vanilla's Start.
        zitimc$preparing = true;
        Screen self = this;
        // The settings as saved by this Start: a later Start's request replaces it.
        ZitiMc.HostRequest request = ZitiMc.hostRequest();
        zitimc$request = request;
        CompletableFuture.supplyAsync(() -> {
            try {
                return ZitiMc.prepareHost(n, request);
            } catch (IOException e) {
                throw new CompletionException(e);
            }
        }).whenComplete((service, t) -> minecraft.execute(() -> {
            zitimc$preparing = false;
            zitimc$request = null;
            if (t != null) {
                Throwable why = t instanceof CompletionException && t.getCause() != null ? t.getCause() : t;
                if (why instanceof ZitiMc.SupersededException) {
                    // A later start or a closed screen replaced this one: nothing to show.
                    ZitiMc.LOG.info("Host start on {} dropped: {}", n.hostLabel, why.getMessage());
                    return;
                }
                ZitiMc.LOG.error("Preparing to host on {} failed", n.hostLabel, why);
                ZitiMc.reportHostError(n.hostLabel + " hosting failed: " + why.getMessage());
                if (minecraft.screen == self) minecraft.setScreen(null);
                return;
            }
            // The player left the screen while it was preparing: do not open the world. The service
            // goes only to this start, so it never reaches a later /publish or another screen's start.
            if (minecraft.screen != self) return;
            // Saved here, on the client thread, only if no later start saved its settings since.
            if (n == Network.ZROK && !ZitiMc.commitHost(request, service)) return;
            ZitiMc.setLanHost(n, service);
            zitimc$pressVanillaStart();
        }));
    }

    @Unique
    private void zitimc$pressVanillaStart() {
        if (zitimc$vanillaStart != null) ((ButtonAccessor) zitimc$vanillaStart).openziti$onPress().onPress(zitimc$vanillaStart);
    }

    @Inject(method = "render", at = @At("HEAD"), cancellable = true)
    private void zitimc$render(GuiGraphics g, int mouseX, int mouseY, float partialTick, CallbackInfo ci) {
        ci.cancel();
        zitimc$updateStart();
        super.render(g, mouseX, mouseY, partialTick);
        int cx = width / 2;
        int x = cx - 155;
        Network n = zitimc$network;
        Component title = n == Network.INTERNET ? this.title : Component.literal("Open to Friends over " + n.hostLabel);
        g.drawCenteredString(font, title, cx, zitimc$titleY, Ui.WHITE);
        if (zitimc$infoY >= 0) g.drawCenteredString(font, INFO_TEXT, cx, zitimc$infoY, Ui.LABEL);
        switch (n) {
            case INTERNET -> zitimc$label(g, PORT_INFO_TEXT, portEdit);
            case OPENZITI -> {
                zitimc$label(g, Component.literal("Identity File"), zitimc$choose);
                Gfx.drawString(g, font, zitimc$identity.statusLine(font, FIELD_W), x + LABEL_W, zitimc$identityHintY, Ui.HINT);
                zitimc$label(g, Component.literal("Service Name"), zitimc$serviceBox);
                String service = zitimc$service.trim();
                Gfx.drawString(g, font, service.isEmpty()
                    ? Ui.colored("Friends use this name on Add Server", Ui.HINT)
                    : zitimc$friendsHint("Friends join with Service Name ", service),
                    x + LABEL_W, zitimc$friendsHintY, Ui.HINT);
            }
            case ZROK -> {
                zitimc$label(g, Component.literal("Share Name"), zitimc$shareBox);
                String problem = Zrok2Tokens.problem(zitimc$share);
                String name = Zrok2Tokens.name(zitimc$share);
                Component hint = problem != null ? Ui.colored(Ui.fit(font, problem, FIELD_W), Ui.RED)
                    : name.isEmpty() ? Ui.colored("A random name is made when you start", Ui.HINT)
                    : zitimc$friendsHint("Friends join with Share Name ", name);
                Gfx.drawString(g, font, hint, x + LABEL_W, zitimc$friendsHintY, Ui.HINT);
                zitimc$label(g, Component.literal("Who Can Join"), zitimc$openButton);
                if (zitimc$emailsBox.visible) zitimc$label(g, Component.literal("Friends' Emails"), zitimc$emailsBox);
                if (zitimc$tokenBox.visible) {
                    zitimc$label(g, Component.literal("zrok Enable Token"), zitimc$tokenBox);
                    if (!zitimc$signup.visible) {
                        Gfx.drawString(g, font, Ui.fit(font, "From your zrok account page. Needed once.", FIELD_W),
                            x + LABEL_W, zitimc$tokenHintY, Ui.HINT);
                    }
                }
            }
        }
    }

    /** Leaving the screen while it prepares gives the start up, so it never reaches zrok2 or the settings. */
    @Override
    public void removed() {
        super.removed();
        if (zitimc$preparing && zitimc$request != null) {
            ZitiMc.abandon(zitimc$request);
            zitimc$request = null;
        }
    }

    /** "Friends join with Share Name my-world", the name in yellow and cut to fit. */
    @Unique
    private Component zitimc$friendsHint(String before, String value) {
        return Ui.hint(before, Ui.fit(font, value, FIELD_W - font.width(before)), "");
    }

    /** A field's label, in the column left of it, level with its text. */
    @Unique
    private void zitimc$label(GuiGraphics g, Component label, AbstractWidget field) {
        Gfx.drawString(g, font, label, width / 2 - 155, field.getY() + 6, Ui.LABEL);
    }

    @Override
    public void onFilesDrop(List<Path> paths) {
        if (zitimc$network == Network.OPENZITI) zitimc$identity.drop(paths);
    }
}
