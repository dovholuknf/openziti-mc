package org.openziti.minecraft.screens.mixin;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import org.openziti.minecraft.ZitiMc;
import org.openziti.minecraft.compat.Cycles;
import org.openziti.minecraft.compat.ServerInfoScreen;
import org.openziti.minecraft.compat.Widgets;
import org.openziti.minecraft.net.DialPlan;
import org.openziti.minecraft.net.Network;
import org.openziti.minecraft.net.NetworkHolder;
import org.openziti.minecraft.screens.EditServerDraw;
import org.openziti.minecraft.screens.IdentityPicker;
import org.openziti.minecraft.screens.NetworkScreens;
import org.openziti.minecraft.screens.ZrokSignup;
import org.openziti.minecraft.compat.TokenBox;
import org.openziti.minecraft.zrok2.Zrok2Tokens;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.nio.file.Path;
import java.util.List;
import java.util.function.Consumer;

/**
 * Add Server / Edit Server Info: adds {@code Network: Internet / LAN | OpenZiti | zrok} above
 * Server Name. Internet / LAN is the vanilla Server Address. OpenZiti asks for an identity
 * file and a service; zrok for a share name, and the account token if this computer has no
 * zrok2 environment yet. The address vanilla saves is the service, or {@code ozmc-} plus the
 * share name; the network and identity go into servers.dat next to it. The screen is
 * {@code EditServerScreen} up to 1.21.8 and {@code ManageServerScreen} from 1.21.9.
 *
 * <p>Minecraft 26.x copy: widget visibility through {@link Widgets}, and the drawing in {@link #zitimc$draw}, which
 * each band's EditServerScreenRenderMixin calls (the render signature changed in 26.4).
 */
@Mixin(targets = ServerInfoScreen.TARGET)
public abstract class EditServerScreenMixin extends Screen implements EditServerDraw {

    @Shadow private EditBox nameEdit;
    @Shadow private EditBox ipEdit;
    @Shadow private Button addButton;
    @Shadow @Final private ServerData serverData;
    @Shadow @Final private static Component NAME_LABEL;
    @Shadow @Final private static Component IP_LABEL;

    @Shadow protected abstract void updateAddButtonStatus();

    @Unique private static final int W = 200;
    @Unique private static final int Y = 102;

    @Unique private Network zitimc$network;
    @Unique private IdentityPicker zitimc$identity;
    @Unique private String zitimc$internetIp = "";
    @Unique private String zitimc$service = "";
    @Unique private String zitimc$share = "";
    @Unique private String zitimc$token = "";

    @Unique private CycleButton<Network> zitimc$networkButton;
    @Unique private Button zitimc$choose;
    @Unique private EditBox zitimc$serviceBox;
    @Unique private EditBox zitimc$shareBox;
    @Unique private EditBox zitimc$tokenBox;
    @Unique private Button zitimc$signup;
    @Unique private AbstractWidget zitimc$packs;
    @Unique private Button zitimc$cancel;
    /** How far the form moves up on windows too short for it (GUI height 240), 0 or less. */
    @Unique private int zitimc$dy;

    protected EditServerScreenMixin(Component title) {
        super(title);
    }

    @Inject(method = "init", at = @At("TAIL"))
    private void zitimc$init(CallbackInfo ci) {
        if (zitimc$network == null) {
            NetworkHolder h = (NetworkHolder) serverData;
            String ip = serverData.ip == null ? "" : serverData.ip.trim();
            Network n = h.openziti$network();
            if (n == null) n = ip.isEmpty() ? Network.INTERNET : DialPlan.guess(ip);
            zitimc$network = n;
            String identity = h.openziti$identity();
            zitimc$identity = new IdentityPicker(identity == null || identity.isBlank()
                ? ZitiMc.config().identityPath : identity, this::zitimc$sync);
            switch (n) {
                case INTERNET -> zitimc$internetIp = ip;
                case OPENZITI -> zitimc$service = ip;
                case ZROK -> zitimc$share = Zrok2Tokens.name(ip);
            }
        }

        zitimc$packs = null;
        zitimc$cancel = null;
        for (GuiEventListener l : children()) {
            if (l instanceof CycleButton<?> c) zitimc$packs = c;
            else if (l instanceof Button b && b != addButton && b.getMessage().equals(CommonComponents.GUI_CANCEL)) {
                zitimc$cancel = b;
            }
        }

        int x = width / 2 - 100;
        zitimc$networkButton = addRenderableWidget(Cycles.<Network>builder(n -> Component.literal(n.joinLabel), zitimc$network)
            .withValues(Network.values())
            .create(x, 34, W, 20, Component.literal("Network"), (b, v) -> {
                zitimc$network = v;
                zitimc$sync();
            }));
        zitimc$choose = addRenderableWidget(Button.builder(Component.literal("Choose Identity File..."),
            b -> zitimc$identity.choose()).bounds(x, 0, W, 20).build());
        zitimc$serviceBox = zitimc$box(x, "Service Name", 256, zitimc$service, v -> {
            zitimc$service = v;
            zitimc$sync();
        });
        zitimc$shareBox = zitimc$box(x, "Share Name", Zrok2Tokens.MAX_TOKEN, zitimc$share, v -> {
            zitimc$share = v;
            zitimc$sync();
        });
        zitimc$tokenBox = zitimc$box(new TokenBox(font, x, 0, W, 20, Component.literal("zrok Enable Token")), 128,
            zitimc$token, v -> {
                zitimc$token = v;
                zitimc$sync();
            });
        zitimc$tokenBox.setTooltip(Tooltip.create(NetworkScreens.tokenTooltip()));
        zitimc$signup = addRenderableWidget(ZrokSignup.button(x, W, this));
        zitimc$signup.setTooltip(Tooltip.create(Component.literal("Opens " + ZrokSignup.URL + " in your browser.")));
        zitimc$sync();
    }

    @Unique
    private EditBox zitimc$box(int x, String narration, int max, String value,
                               java.util.function.Consumer<String> onChange) {
        return zitimc$box(new EditBox(font, x, 0, W, 20, Component.literal(narration)), max, value, onChange);
    }

    @Unique
    private EditBox zitimc$box(EditBox box, int max, String value, java.util.function.Consumer<String> onChange) {
        box.setMaxLength(max);
        box.setValue(value);
        box.setResponder(onChange);
        return addRenderableWidget(box);
    }

    @Unique
    private boolean zitimc$needsToken() {
        return !ZitiMc.zrok2Ready();
    }

    /** First y below the network rows, where Server Resource Packs goes. */
    @Unique
    private int zitimc$bottom() {
        return switch (zitimc$network) {
            case INTERNET -> Y + 42;
            case OPENZITI -> Y + 115;
            case ZROK -> !zitimc$needsToken() ? Y + 58 : ZrokSignup.offered() ? Y + 102 : Y + 98;
        };
    }

    /** Puts the chosen network's value into vanilla's address box and lays the rows out. */
    @Unique
    private void zitimc$sync() {
        if (ipEdit == null || zitimc$networkButton == null) return;
        Network n = zitimc$network;
        String address = switch (n) {
            case INTERNET -> zitimc$internetIp;
            case OPENZITI -> zitimc$service.trim();
            case ZROK -> Zrok2Tokens.name(zitimc$share).isEmpty() ? "" : Zrok2Tokens.token(zitimc$share);
        };
        if (!ipEdit.getValue().equals(address)) {
            // Vanilla's responder would store this as the Internet address; keep that one apart.
            Network keep = zitimc$network;
            String internet = zitimc$internetIp;
            ipEdit.setValue(address);
            zitimc$network = keep;
            if (keep != Network.INTERNET) zitimc$internetIp = internet;
        }

        // Server Resource Packs, Done, Cancel. Closer together, then side by side, then the whole form moved up (and
        // the title left out) on windows too short for that.
        int b0 = zitimc$bottom();
        zitimc$dy = Math.max(-40, Math.min(0, (height - 4) - (b0 + 44)));
        int dy = zitimc$dy;
        int top = Y + dy;
        zitimc$networkButton.setY(34 + dy);
        nameEdit.setY(74 + dy);

        Widgets.setVisible(ipEdit, n == Network.INTERNET);
        ipEdit.setY(top + 12);
        Widgets.setVisible(zitimc$choose, n == Network.OPENZITI);
        zitimc$choose.setY(top + 35);
        Widgets.setVisible(zitimc$serviceBox, n == Network.OPENZITI);
        zitimc$serviceBox.setY(top + 85);
        Widgets.setVisible(zitimc$shareBox, n == Network.ZROK);
        zitimc$shareBox.setY(top + 12);
        Widgets.setVisible(zitimc$tokenBox, n == Network.ZROK && zitimc$needsToken());
        zitimc$tokenBox.setY(top + 52);
        // In place of the hint under the token box, as up to 1.21.11.
        Widgets.setVisible(zitimc$signup, Widgets.visible(zitimc$tokenBox) && ZrokSignup.offered());
        zitimc$signup.setY(top + 76);

        int b = b0 + dy;
        int x = width / 2 - 100;
        if (zitimc$packs != null) zitimc$packs.setY(b);
        int gap = b + 86 <= height - 4 ? 42 : 24;
        if (b + gap + 44 <= height - 4) {
            zitimc$place(addButton, x, b + gap, W);
            zitimc$place(zitimc$cancel, x, b + gap + 24, W);
        } else {
            zitimc$place(addButton, x, b + 24, 98);
            zitimc$place(zitimc$cancel, x + 102, b + 24, 98);
        }
        updateAddButtonStatus();
    }

    @Unique
    private static void zitimc$place(AbstractWidget w, int x, int y, int width) {
        if (w == null) return;
        w.setX(x);
        w.setY(y);
        w.setWidth(width);
    }

    @Inject(method = "updateAddButtonStatus", at = @At("TAIL"))
    private void zitimc$updateAddButton(CallbackInfo ci) {
        if (zitimc$network == null || zitimc$network == Network.INTERNET) {
            if (zitimc$network == Network.INTERNET && ipEdit != null) zitimc$internetIp = ipEdit.getValue();
            if (addButton != null) addButton.setTooltip(null);
            return;
        }
        if (addButton == null || nameEdit == null) return;
        Component why = null;
        if (zitimc$network == Network.OPENZITI) {
            if (!zitimc$identity.ready()) why = Component.literal("Choose an identity file first");
            else if (zitimc$service.isBlank()) why = Component.literal("Enter the service name");
        } else {
            String name = Zrok2Tokens.name(zitimc$share);
            String problem = Zrok2Tokens.problem(name);
            zitimc$shareBox.setTextColor(problem == null ? 0xFFE0E0E0 : IdentityPicker.RED);
            if (name.isEmpty()) why = Component.literal("Enter the share name your friend gave you");
            else if (problem != null) why = Component.literal(problem);
            else if (zitimc$needsToken() && zitimc$token.isBlank()) {
                why = Component.literal("Enter your zrok enable token");
            }
        }
        if (nameEdit.getValue().isEmpty()) why = why == null ? Component.literal("Enter a server name") : why;
        addButton.active = why == null;
        addButton.setTooltip(why == null ? null : Tooltip.create(why));
    }

    @Inject(method = "onAdd", at = @At("HEAD"))
    private void zitimc$saveNetwork(CallbackInfo ci) {
        NetworkHolder h = (NetworkHolder) serverData;
        h.openziti$setNetwork(zitimc$network);
        h.openziti$setIdentity(zitimc$network == Network.OPENZITI ? zitimc$identity.path() : null);
        if (zitimc$network == Network.OPENZITI) {
            // New servers start from the identity used last.
            ZitiMc.config().identityPath = zitimc$identity.path();
            ZitiMc.saveConfig();
        }
        if (zitimc$network == Network.ZROK && Widgets.visible(zitimc$tokenBox) && !zitimc$token.isBlank()) {
            NetworkScreens.enableZrok(zitimc$token.trim());
        }
    }

    /** Everything vanilla drew after its widgets, laid out for the network rows; {@code widget} draws one widget. */
    @Override
    public void zitimc$draw(GuiGraphicsExtractor g, Consumer<AbstractWidget> widget) {
        int cx = width / 2;
        int x = cx - 100;
        int dy = zitimc$dy;
        int top = Y + dy;
        // Above the Network row while there is room for it.
        if (dy >= -6) g.centeredText(font, title, cx, 17 + dy, IdentityPicker.WHITE);
        g.text(font, NAME_LABEL, x, 62 + dy, IdentityPicker.GRAY);
        widget.accept(nameEdit);
        switch (zitimc$network) {
            case INTERNET -> {
                g.text(font, IP_LABEL, x, top, IdentityPicker.GRAY);
                widget.accept(ipEdit);
            }
            case OPENZITI -> {
                g.text(font, "Identity File", x, top, IdentityPicker.GRAY);
                zitimc$identity.render(g, font, x, top + 12, W);
                g.centeredText(font, "or drop the file on this window", cx, top + 59, IdentityPicker.GRAY);
                g.text(font, "Service Name", x, top + 73, IdentityPicker.GRAY);
            }
            case ZROK -> {
                g.text(font, "Share Name", x, top, IdentityPicker.GRAY);
                if (zitimc$needsToken()) {
                    g.text(font, "zrok Enable Token", x, top + 40, IdentityPicker.GRAY);
                    if (!Widgets.visible(zitimc$signup)) {
                        g.text(font, "From your account page at zrok.io", x, top + 78, IdentityPicker.GRAY);
                    }
                } else {
                    String error = ZitiMc.zrok2Error();
                    if (error != null) {
                        g.text(font, font.plainSubstrByWidth("zrok: " + error, W), x, top + 38, IdentityPicker.RED);
                    } else {
                        g.text(font, "zrok is ready", x, top + 38, IdentityPicker.GREEN);
                    }
                }
            }
        }
    }

    @Override
    public void onFilesDrop(List<Path> paths) {
        if (zitimc$network == Network.OPENZITI) zitimc$identity.drop(paths);
    }
}
