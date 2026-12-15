package org.openziti.minecraft.fabric;

import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;
import me.shedaniel.clothconfig2.api.ConfigBuilder;
import me.shedaniel.clothconfig2.api.ConfigCategory;
import me.shedaniel.clothconfig2.api.ConfigEntryBuilder;
import me.shedaniel.clothconfig2.impl.builders.SubCategoryBuilder;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import org.openziti.ZitiContext;
import org.openziti.minecraft.ZitiMc;
import org.openziti.minecraft.compat.ClientUi;
import org.openziti.minecraft.config.ZitiMcConfig;
import org.openziti.minecraft.net.Network;
import org.openziti.minecraft.screens.NetworkScreens;
import org.openziti.minecraft.zrok2.Zrok2Environment;
import org.openziti.minecraft.zrok2.Zrok2Mode;
import org.openziti.minecraft.zrok2.Zrok2Tokens;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

/**
 * Cloth Config screen for OpenZiti MC, built by hand (ConfigBuilder) so it can open with a
 * status block: the OpenZiti identity, the zrok environment, and each network's connection.
 * The settings below it are read when the mod hosts or joins, so none needs a restart.
 */
public final class ZitiMcModMenu implements ModMenuApi {

    private static final String KEY = "text.autoconfig.openziti.option.";

    @Override
    public ConfigScreenFactory<?> getModConfigScreenFactory() {
        return parent -> {
            ZitiMcConfig cfg = ZitiMc.config();
            // What the menu shows. A start may save a share while the menu is open (a /publish reserving a random
            // name): on save only the share fields the player edited are written, so that share is not lost.
            boolean openBefore = cfg.zrok2ShareOpen;
            String nameBefore = cfg.zrok2ShareName;
            List<String> grantsBefore = cfg.zrok2AccessGrants == null ? List.of() : List.copyOf(cfg.zrok2AccessGrants);
            // Cloth saves each field in turn, then runs the saving runnable. The share fields are kept
            // here and written there all at once under the settings lock, so a /publish committing an
            // older start's share never sees half of them.
            String[] newName = {cfg.zrok2ShareName};
            boolean[] newOpen = {cfg.zrok2ShareOpen};
            List<List<String>> newGrants = new java.util.ArrayList<>();
            newGrants.add(cfg.zrok2AccessGrants);

            ConfigBuilder builder = ConfigBuilder.create()
                .setParentScreen(parent)
                .setTitle(Component.translatable("text.autoconfig.openziti.title"))
                .setSavingRunnable(() -> {
                    boolean liveOpen;
                    String liveName;
                    synchronized (ZitiMc.SETTINGS_LOCK) {
                        liveOpen = cfg.zrok2ShareOpen;
                        liveName = cfg.zrok2ShareName;
                        List<String> liveGrants = cfg.zrok2AccessGrants == null ? List.of() : cfg.zrok2AccessGrants;
                        List<String> editedGrants = newGrants.get(0) == null ? List.of() : newGrants.get(0);
                        String name = java.util.Objects.equals(newName[0], nameBefore) ? liveName : newName[0];
                        boolean open = newOpen[0] == openBefore ? liveOpen : newOpen[0];
                        List<String> grants = editedGrants.equals(grantsBefore) ? liveGrants : editedGrants;
                        if (!java.util.Objects.equals(name, liveName) || open != liveOpen || !grants.equals(liveGrants)) {
                            // A start still running was asked for the settings these replace.
                            ZitiMc.shareSettingsChanged();
                        }
                        cfg.zrok2ShareName = name;
                        cfg.zrok2ShareOpen = open;
                        cfg.zrok2AccessGrants = new java.util.ArrayList<>(grants);
                        // A remake agreed for one share never carries over to a share with another name,
                        // even when the question below is not asked.
                        if (!Zrok2Tokens.name(name).equals(Zrok2Tokens.name(liveName))) {
                            cfg.zrok2RemakeShare = false;
                            cfg.zrok2RemakeConfirmed = "";
                        }
                    }
                    save();
                    // Against the settings this save replaced, so a share saved while the menu was open is not
                    // taken for the player's rename.
                    confirmShareChange(cfg, liveOpen, liveName);
                });

            ConfigEntryBuilder eb = builder.entryBuilder();
            ConfigCategory cat = builder.getOrCreateCategory(Component.literal("Settings"));

            // -- Status ----------------------------------------------------------

            cat.addEntry(eb.startTextDescription(identityStatus(cfg.identityPath)).build());
            cat.addEntry(eb.startTextDescription(connectionStatus("OpenZiti", ZitiMc.openZitiContextOrNull(null))).build());
            cat.addEntry(eb.startTextDescription(zrokStatus(ZitiMc.zrok2Root())).build());
            cat.addEntry(eb.startTextDescription(connectionStatus("zrok", ZitiMc.zrokContextOrNull())).build());
            cat.addEntry(eb.startTextDescription(Component.translatable("text.openziti.settings.intro")
                .withStyle(ChatFormatting.GRAY)).build());

            // -- Your zrok share -------------------------------------------------

            cat.addEntry(eb.startBooleanToggle(Component.translatable(KEY + "networkDebug"), cfg.networkDebug)
                .setDefaultValue(false)
                .setTooltip(Component.translatable(KEY + "networkDebug.@Tooltip"))
                .setSaveConsumer(v -> {
                    cfg.networkDebug = v;
                    ZitiMc.applyNetworkDebug();
                })
                .build());

            SubCategoryBuilder share = eb.startSubCategory(Component.translatable("text.openziti.settings.zrokShare"));
            share.setExpanded(true);
            share.add(eb.startStrField(Component.translatable(KEY + "zrok2ShareName"), cfg.zrok2ShareName)
                // Cloth has no plain button entry; the field's reset arrow is the "make a name" button.
                .setDefaultValue(Zrok2Tokens::randomName)
                .setErrorSupplier(v -> Optional.ofNullable(Zrok2Tokens.problem(v)).map(Component::literal))
                .setTooltip(Component.translatable(KEY + "zrok2ShareName.@Tooltip"))
                .setSaveConsumer(v -> newName[0] = Zrok2Tokens.name(v))
                .build());
            share.add(eb.startBooleanToggle(Component.translatable(KEY + "zrok2ShareOpen"), cfg.zrok2ShareOpen)
                .setDefaultValue(false)
                .setYesNoTextSupplier(open -> Component.literal(open ? "Any zrok Account" : "Closed"))
                .setTooltip(Component.translatable(KEY + "zrok2ShareOpen.@Tooltip"))
                .setSaveConsumer(v -> newOpen[0] = v)
                .build());
            share.add(eb.startStrList(Component.translatable(KEY + "zrok2AccessGrants"), cfg.zrok2AccessGrants)
                .setDefaultValue(List.of())
                .setTooltip(Component.translatable(KEY + "zrok2AccessGrants.@Tooltip"))
                .setSaveConsumer(v -> newGrants.set(0, NetworkScreens.emails(String.join(",", v))))
                .build());
            cat.addEntry(share.build());

            // -- OpenZiti --------------------------------------------------------
            // identityPath is not a field: the status line shows it, and Add Server and Open to
            // LAN choose it with a file picker. A hand edit of config/openziti.json still works.

            SubCategoryBuilder oz = eb.startSubCategory(Component.literal("OpenZiti"));
            oz.setExpanded(true);
            oz.add(eb.startStrField(Component.translatable(KEY + "serviceName"), cfg.serviceName)
                .setDefaultValue("openziti-mc")
                .setTooltip(Component.translatable(KEY + "serviceName.@Tooltip"))
                .setSaveConsumer(v -> cfg.serviceName = v.trim())
                .build());
            cat.addEntry(oz.build());

            // -- Dedicated server and /publish -----------------------------------

            SubCategoryBuilder server = eb.startSubCategory(Component.translatable("text.openziti.settings.server"));
            server.setExpanded(true);
            server.add(eb.startSelector(Component.translatable(KEY + "serverNetwork"),
                    new Network[] {Network.INTERNET, Network.OPENZITI, Network.ZROK}, !cfg.serverEnabled ? Network.INTERNET : ZitiMc.serverNetwork(cfg))
                .setDefaultValue(Network.INTERNET)
                .setNameProvider(n -> Component.literal(n == Network.INTERNET ? "Plain TCP (vanilla)" : n.hostLabel))
                .setTooltip(Component.translatable(KEY + "serverNetwork.@Tooltip"))
                .setSaveConsumer(n -> {
                    cfg.serverEnabled = n != Network.INTERNET;
                    // zrok2Mode is left alone: it also picks how old dotless server entries are joined.
                    if (n != Network.INTERNET) cfg.serverNetwork = n.id;
                })
                .build());
            cat.addEntry(server.build());

            return builder.build();
        };
    }

    /** Through ZitiMc.saveConfig, the one writer of config/openziti.json, so it never overlaps a /publish save. */
    private static void save() {
        ZitiMc.saveConfig();
    }

    /**
     * Asks before keeping a change that drops friends from the hosted share: a new share name
     * gives friends a new name to join with, and a new open/closed setting makes the mod delete
     * and remake the share. "No" puts the old values back.
     */
    private static void confirmShareChange(ZitiMcConfig cfg, boolean openBefore, String nameBefore) {
        String oldName = Zrok2Tokens.name(nameBefore);
        if (oldName.isEmpty()) return;
        String oldToken = Zrok2Tokens.token(oldName);
        Zrok2Mode z = ZitiMc.zrok2OrNull();
        if (z != null && !z.madeShare(oldToken) && !oldToken.equals(ZitiMc.zrok2HostedShare())) return;

        String newName = Zrok2Tokens.name(cfg.zrok2ShareName);
        boolean nameChanged = !newName.equals(oldName);
        // A new name means a new share, which gets the new open/closed setting when it is made.
        boolean modeChanged = !nameChanged && cfg.zrok2ShareOpen != openBefore;
        if (!nameChanged && !modeChanged) return;

        // Cloth opens its next screen after this runnable returns. Queue from another thread so
        // the question opens after that screen, then return to it.
        Minecraft mc = Minecraft.getInstance();
        CompletableFuture.runAsync(() -> mc.execute(() -> {
            Screen next = ClientUi.screen(mc);
            it.unimi.dsi.fastutil.booleans.BooleanConsumer answer = yes -> {
                synchronized (ZitiMc.SETTINGS_LOCK) {
                    // A remake agreed for one share or mode never applies to another.
                    cfg.zrok2RemakeShare = false;
                    if (yes) {
                        cfg.zrok2RemakeConfirmed = modeChanged ? Zrok2Tokens.remakeKey(oldToken, cfg.zrok2ShareOpen) : "";
                    } else {
                        cfg.zrok2ShareOpen = openBefore;
                        cfg.zrok2ShareName = nameBefore;
                        cfg.zrok2RemakeConfirmed = "";
                    }
                    ZitiMc.shareSettingsChanged();
                }
                save();
                ClientUi.setScreen(mc, next);
            };
            ClientUi.setScreen(mc, nameChanged
                ? NetworkScreens.confirmNameScreen(answer, newName, oldName)
                : NetworkScreens.confirmModeScreen(answer, cfg.zrok2ShareOpen, oldToken));
        }));
    }

    /** {@code path} relative to the game folder when it is inside it, so it fits on one line. */
    private static String shortPath(Path path) {
        Path p = path.toAbsolutePath().normalize();
        try {
            Path game = FabricLoader.getInstance().getGameDir().toAbsolutePath().normalize();
            if (p.startsWith(game)) return game.relativize(p).toString().replace('\\', '/');
        } catch (Throwable ignored) {
            // the full path is fine too
        }
        return p.toString();
    }

    private static MutableComponent line(String label, String state, ChatFormatting color) {
        return Component.literal(label + ": ").withStyle(ChatFormatting.WHITE)
            .append(Component.literal(state).withStyle(color));
    }

    private static Component gray(String text) {
        return Component.literal(text).withStyle(ChatFormatting.GRAY);
    }

    private static Component identityStatus(String identityPath) {
        Path p = Paths.get(identityPath);
        if (Files.isRegularFile(p)) {
            return line("OpenZiti identity", "found", ChatFormatting.GREEN).append(gray("  " + shortPath(p)));
        }
        return line("OpenZiti identity", "none yet", ChatFormatting.YELLOW)
            .append(gray("  Choose one on Add Server or Open to LAN."));
    }

    private static Component zrokStatus(Path root) {
        String error = ZitiMc.zrok2Error();
        if (error != null) return line("zrok", error, ChatFormatting.RED);
        Zrok2Mode z = ZitiMc.zrok2OrNull();
        if (z == null) {
            if (Zrok2Environment.exists(root)) {
                return line("zrok", "set up", ChatFormatting.GREEN).append(gray("  Loads when you first join or host."));
            }
            return line("zrok", "not set up", ChatFormatting.YELLOW)
                .append(gray("  Enter your zrok enable token on Add Server or Open to LAN."));
        }
        String hosted = ZitiMc.zrok2HostedShare();
        MutableComponent c = line("zrok", "ready", ChatFormatting.GREEN);
        if (hosted != null) {
            c.append(gray("  Hosting Share Name ")).append(Component.literal(Zrok2Tokens.name(hosted)).withStyle(ChatFormatting.YELLOW));
        }
        return c;
    }

    private static Component connectionStatus(String which, ZitiContext ctx) {
        String label = which + " connection";
        if (ctx == null) return line(label, "not started", ChatFormatting.GRAY).append(gray("  Starts when you first join or host."));
        ZitiContext.Status status = ctx.getStatus();
        if (status instanceof ZitiContext.Status.Active) return line(label, "connected", ChatFormatting.GREEN);
        if (status instanceof ZitiContext.Status.Loading) return line(label, "connecting...", ChatFormatting.YELLOW);
        if (status instanceof ZitiContext.Status.NeedsAuth) return line(label, "needs sign-in", ChatFormatting.YELLOW);
        if (status instanceof ZitiContext.Status.NotAuthorized) return line(label, "not authorized", ChatFormatting.RED);
        if (status instanceof ZitiContext.Status.Unavailable) return line(label, "network unavailable", ChatFormatting.RED);
        if (status instanceof ZitiContext.Status.Disabled) return line(label, "disabled", ChatFormatting.RED);
        return line(label, status.getClass().getSimpleName(), ChatFormatting.GRAY);
    }
}
