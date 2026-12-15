package org.openziti.minecraft.screens.mixin;

import net.minecraft.client.gui.GuiGraphics;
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
import org.openziti.minecraft.compat.Gfx;
import org.openziti.minecraft.ZitiMc;
import org.openziti.minecraft.compat.TokenBox;
import org.openziti.minecraft.compat.Cycles;
import org.openziti.minecraft.compat.ServerInfoScreen;
import org.openziti.minecraft.net.DialPlan;
import org.openziti.minecraft.net.Network;
import org.openziti.minecraft.net.NetworkHolder;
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

import java.nio.file.Path;
import java.util.List;

/**
 * Add Server / Edit Server Info: adds {@code Network: Internet / LAN | OpenZiti | zrok} above
 * Server Name. Internet / LAN is the vanilla Server Address. OpenZiti asks for an identity
 * file and a service; zrok for a share name, and the account token if this computer has no
 * zrok2 environment yet. The address vanilla saves is the service, or {@code ozmc-} plus the
 * share name; the network and identity go into servers.dat next to it. The screen is
 * {@code EditServerScreen} up to 1.21.8 and {@code ManageServerScreen} from 1.21.9.
 *
 * <p>Layout: vanilla's column of labelled fields, top to bottom: Network, Server Name, the
 * network's fields, Server Resource Packs, Done and Cancel. A short screen (GUI scale 3 in a
 * 1280x720 window is 240 high) gets smaller gaps and Done and Cancel side by side.
 */
@Mixin(targets = ServerInfoScreen.TARGET)
public abstract class EditServerScreenMixin extends Screen {

    @Shadow private EditBox nameEdit;
    @Shadow private EditBox ipEdit;
    @Shadow private Button addButton;
    @Shadow @Final private ServerData serverData;
    @Shadow @Final private static Component NAME_LABEL;
    @Shadow @Final private static Component IP_LABEL;

    @Shadow protected abstract void updateAddButtonStatus();

    @Unique private static final int W = 200;

    /** y of the title and of each label and hint, set by the layout. */
    @Unique private int zitimc$titleY = 17;
    @Unique private int zitimc$nameLabelY;
    @Unique private int zitimc$labelY;
    @Unique private int zitimc$hintY;
    @Unique private int zitimc$label2Y;
    @Unique private int zitimc$hint2Y;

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
        zitimc$networkButton.setTooltip(Tooltip.create(Component.literal(
            "Internet / LAN: a server address, as in vanilla.\n"
                + "OpenZiti: a service on an OpenZiti network, reached with your identity file.\n"
                + "zrok: a friend's zrok share, reached with your zrok account.")));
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

    /** Height of the network's rows: labels, fields and the hint lines under them. */
    @Unique
    private int zitimc$sectionHeight() {
        int field = Ui.LABEL_GAP + Ui.ROW;
        return switch (zitimc$network) {
            case INTERNET -> field;
            case OPENZITI -> field + 2 + Ui.LINE + Ui.GAP + field;
            case ZROK -> field + 2 + Ui.LINE + (zitimc$needsToken()
                ? Ui.GAP + field + (ZrokSignup.offered() ? Ui.GAP + Ui.ROW : 2 + Ui.LINE) : 2 + Ui.LINE);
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

        // Title, Network, Server Name, the network's fields, Resource Packs, Done, Cancel.
        int section = zitimc$sectionHeight();
        int roomyTotal = 17 + 9 + 12 + Ui.ROW + 8 + Ui.LABEL_GAP + Ui.ROW + 8 + section + 12 + Ui.ROW + 12
            + Ui.ROW + Ui.GAP + Ui.ROW;
        boolean room = roomyTotal + 4 <= height;
        int gap = room ? 8 : 4;
        int y = room ? 17 : 6;
        zitimc$titleY = y;
        y += 9 + (room ? 12 : 6);
        zitimc$networkButton.setY(y);
        y += Ui.ROW + gap;
        zitimc$nameLabelY = y;
        nameEdit.setY(y + Ui.LABEL_GAP);
        y += Ui.LABEL_GAP + Ui.ROW + gap;

        ipEdit.visible = n == Network.INTERNET;
        zitimc$choose.visible = n == Network.OPENZITI;
        zitimc$serviceBox.visible = n == Network.OPENZITI;
        zitimc$shareBox.visible = n == Network.ZROK;
        zitimc$tokenBox.visible = n == Network.ZROK && zitimc$needsToken();
        zitimc$signup.visible = zitimc$tokenBox.visible && ZrokSignup.offered();
        zitimc$labelY = y;
        AbstractWidget first = switch (n) {
            case INTERNET -> ipEdit;
            case OPENZITI -> zitimc$choose;
            case ZROK -> zitimc$shareBox;
        };
        first.setY(y + Ui.LABEL_GAP);
        zitimc$hintY = y + Ui.LABEL_GAP + Ui.ROW + 2;
        zitimc$label2Y = zitimc$hintY + Ui.LINE + Ui.GAP;
        zitimc$hint2Y = zitimc$label2Y + Ui.LABEL_GAP + Ui.ROW + 2;
        zitimc$serviceBox.setY(zitimc$label2Y + Ui.LABEL_GAP);
        zitimc$tokenBox.setY(zitimc$label2Y + Ui.LABEL_GAP);
        zitimc$signup.setY(zitimc$label2Y + Ui.LABEL_GAP + Ui.ROW + Ui.GAP);
        y += section + (room ? 12 : gap);

        // Server Resource Packs, Done, Cancel: stacked, or Done and Cancel side by side on short windows.
        int x = width / 2 - 100;
        if (zitimc$packs != null) {
            zitimc$packs.setY(y);
            y += Ui.ROW + (room ? 12 : gap);
        }
        if (y + Ui.ROW + Ui.GAP + Ui.ROW <= height - 4) {
            zitimc$place(addButton, x, y, W);
            zitimc$place(zitimc$cancel, x, y + Ui.ROW + Ui.GAP, W);
        } else {
            zitimc$place(addButton, x, y, 98);
            zitimc$place(zitimc$cancel, x + 102, y, 98);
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
            zitimc$choose.setMessage(zitimc$identity.buttonLabel(font, W - 10));
            zitimc$choose.setTooltip(Tooltip.create(zitimc$identity.tooltip()));
            if (!zitimc$identity.ready()) why = Component.literal(zitimc$identity.error() != null
                ? zitimc$identity.error() : "Choose an identity file first");
            else if (zitimc$service.isBlank()) why = Component.literal("Enter the service name");
        } else {
            String name = Zrok2Tokens.name(zitimc$share);
            String problem = Zrok2Tokens.problem(name);
            zitimc$shareBox.setTextColor(problem == null ? Ui.TEXT : Ui.RED);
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
        if (zitimc$network == Network.ZROK && zitimc$tokenBox.visible && !zitimc$token.isBlank()) {
            NetworkScreens.enableZrok(zitimc$token.trim());
        }
    }

    @Inject(method = "render", at = @At("HEAD"), cancellable = true)
    private void zitimc$render(GuiGraphics g, int mouseX, int mouseY, float partialTick, CallbackInfo ci) {
        ci.cancel();
        super.render(g, mouseX, mouseY, partialTick);
        int cx = width / 2;
        int x = cx - 100;
        g.drawCenteredString(font, title, cx, zitimc$titleY, Ui.WHITE);
        Gfx.drawString(g, font, NAME_LABEL, x, zitimc$nameLabelY, Ui.LABEL);
        nameEdit.render(g, mouseX, mouseY, partialTick);
        switch (zitimc$network) {
            case INTERNET -> {
                Gfx.drawString(g, font, IP_LABEL, x, zitimc$labelY, Ui.LABEL);
                ipEdit.render(g, mouseX, mouseY, partialTick);
            }
            case OPENZITI -> {
                Gfx.drawString(g, font, "Identity File", x, zitimc$labelY, Ui.LABEL);
                Gfx.drawString(g, font, zitimc$identity.statusLine(font, W), x, zitimc$hintY, Ui.HINT);
                Gfx.drawString(g, font, "Service Name", x, zitimc$label2Y, Ui.LABEL);
            }
            case ZROK -> {
                Gfx.drawString(g, font, "Share Name", x, zitimc$labelY, Ui.LABEL);
                String name = Zrok2Tokens.name(zitimc$share);
                String problem = name.isEmpty() ? null : Zrok2Tokens.problem(name);
                String error = ZitiMc.zrok2Error();
                Component hint = problem != null ? Ui.colored(Ui.fit(font, problem, W), Ui.RED)
                    : error != null && !zitimc$needsToken() ? Ui.colored(Ui.fit(font, "zrok: " + error, W), Ui.RED)
                    : Ui.colored("The name your friend gave you", Ui.HINT);
                Gfx.drawString(g, font, hint, x, zitimc$hintY, Ui.HINT);
                if (!zitimc$needsToken() && error == null) {
                    Gfx.drawString(g, font, "zrok is ready", x, zitimc$hintY + Ui.LINE + 2, Ui.GREEN);
                }
                if (zitimc$needsToken()) {
                    Gfx.drawString(g, font, "zrok Enable Token", x, zitimc$label2Y, Ui.LABEL);
                    if (!zitimc$signup.visible) {
                        Gfx.drawString(g, font, Ui.fit(font, "From your zrok account page. Needed once.", W), x,
                            zitimc$hint2Y, Ui.HINT);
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
