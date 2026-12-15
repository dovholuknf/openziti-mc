package org.openziti.minecraft.fabric;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.client.server.LanServerPinger;
import net.minecraft.network.chat.Component;
import org.openziti.minecraft.ZitiMc;
import org.openziti.minecraft.compat.ClientUi;
import org.openziti.minecraft.compat.Toasts;
import org.openziti.minecraft.mixin.IntegratedServerAccessor;
import org.openziti.minecraft.net.ConnectionInfo;
import org.openziti.minecraft.screens.PlayChannel;
import org.openziti.minecraft.upgrade.Upgrade;

public final class ZitiMcFabricClient implements ClientModInitializer {
    private static boolean upgradeToastShown;

    /**
     * Minecraft 26.2 and later have {@code IntegratedServer.unpublishServer()}, which also resets the
     * multiplayer scope that {@code isPublished()} reads there; resetting only the port would leave
     * the world published. Found by name (26.x is not obfuscated); older versions have no such method.
     * Answers null where there is no such method, else whether vanilla unpublished the world: it
     * answers false when the world was not (yet) published.
     */
    private static Boolean vanillaUnpublish(IntegratedServer server) {
        java.lang.reflect.Method unpublish;
        try {
            unpublish = IntegratedServer.class.getMethod("unpublishServer");
        } catch (NoSuchMethodException e) {
            return null;
        }
        try {
            if (unpublish.invoke(server) instanceof Boolean done && done) return true;
            ZitiMc.LOG.warn("The world was not unpublished: vanilla says it is not published");
        } catch (ReflectiveOperationException e) {
            ZitiMc.LOG.warn("Could not unpublish the world: {}", String.valueOf(e.getCause()));
        }
        return false;
    }

    private static boolean hasVanillaUnpublish() {
        try {
            IntegratedServer.class.getMethod("unpublishServer");
            return true;
        } catch (NoSuchMethodException e) {
            return false;
        }
    }

    /** Up to 26.1: stops the LAN announcer and clears the port, which is all isPublished reads there. */
    private static void legacyUnpublish(IntegratedServer integrated) {
        IntegratedServerAccessor published = (IntegratedServerAccessor) integrated;
        LanServerPinger pinger = published.zitimc$getLanPinger();
        if (pinger != null) {
            pinger.interrupt();
            published.zitimc$setLanPinger(null);
        }
        published.zitimc$setPublishedPort(-1);
    }

    @Override
    public void onInitializeClient() {
        ZitiMc.LOG.info("ziti-minecraft fabric client init");
        ZitiMc.setNoticeSink(message -> {
            Minecraft mc = Minecraft.getInstance();
            mc.execute(() -> org.openziti.minecraft.compat.Toasts.show(mc, Component.literal("zrok"), Component.literal(message)));
        });
        ZitiMc.setHostErrorSink(message -> {
            Minecraft mc = Minecraft.getInstance();
            mc.execute(() -> ClientUi.chat(mc, Component.literal(message).withStyle(ChatFormatting.RED)));
        });
        ZitiMc.setHostNoticeSink(message -> {
            Minecraft mc = Minecraft.getInstance();
            mc.execute(() -> ClientUi.chat(mc, Component.literal(message)));
        });
        ZitiMc.setClientThread(task -> Minecraft.getInstance().execute(task));
        // Runs on the client thread after no router accepted an Open to LAN bind: vanilla has already
        // marked the world published and started its LAN announcer, which would refuse a retry.
        ZitiMc.setUnpublishSink(server -> {
            if (!(server instanceof IntegratedServer integrated)
                    || Minecraft.getInstance().getSingleplayerServer() != integrated) return false;
            Boolean vanilla = vanillaUnpublish(integrated);
            if (vanilla != null) return vanilla;
            legacyUnpublish(integrated);
            return true;
        });
        // Runs on the thread whose publishServer failed after its Ziti bind. Up to 26.1 vanilla has already set the
        // port (isPublished reads it), so Open to LAN and /publish would refuse every retry. 26.2 and later set the
        // scope last, so a failed publish is already unpublished there.
        ZitiMc.setPublishFailedSink(server -> {
            if (!(server instanceof IntegratedServer integrated) || hasVanillaUnpublish()) return false;
            legacyUnpublish(integrated);
            return true;
        });
        // Once per join: which network carries the game, styled like the hosting line ("zrok: hosting share ...").
        ClientPlayConnectionEvents.JOIN.register((handler, sender, mc) -> {
            ConnectionInfo.Carrier carrier = ConnectionInfo.carrier(PlayChannel.of(handler));
            if (carrier == null || carrier.hosting()) return;
            String line = "Connected over " + carrier.label() + " (" + carrier.what() + ")";
            ZitiMc.LOG.info(line);
            ClientUi.chat(mc, Component.literal(line));
        });
        // After a 0.4.x upgrade: a toast on the first title screen, and the full line in chat on the first join.
        ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
            if (upgradeToastShown || !(screen instanceof TitleScreen)) return;
            String line = Upgrade.toastLine();
            if (line == null) return;
            upgradeToastShown = true;
            Toasts.show(client, Component.literal("OpenZiti MC upgraded to " + Upgrade.FORMAT), Component.literal(line));
        });
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {
            String notice = Upgrade.takeNotice();
            if (notice == null) return;
            client.execute(() -> ClientUi.chat(client,
                Component.literal(notice).withStyle(ChatFormatting.YELLOW)));
        });
    }
}
