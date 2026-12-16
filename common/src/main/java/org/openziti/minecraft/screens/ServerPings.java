package org.openziti.minecraft.screens;

import net.minecraft.ChatFormatting;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.network.chat.Component;
import org.openziti.minecraft.net.DialPlan;
import org.openziti.minecraft.net.Network;
import org.openziti.minecraft.net.NetworkHolder;

/**
 * Pings each server through its saved network. A zrok share is pinged only when this computer can already dial
 * it (an access this game or the zrok2 CLI made): a ping never makes or removes a zrok access, only a join does.
 * Otherwise the entry says to join once.
 *
 * <p>A ping the mod can explain (the host has not allowed this zrok account, nobody is hosting) fails as any
 * failed ping does, so the entry stops pinging and shows the red icon, and the mod's words replace Minecraft's
 * "Can't connect to server". ServerStatusPingerMixin calls {@link #begin}, OnlineServerEntryMixin {@link #applyNote}.
 */
public final class ServerPings {
    private ServerPings() {}

    /** Before a ping: registers the entry's network for it, and where it reports why it failed. */
    public static void begin(ServerData data) {
        NetworkHolder h = (NetworkHolder) data;
        h.openziti$setPingNote(null);
        String host = ServerAddress.parseString(data.ip).getHost();
        // The full address, not just the host: "myserver:25565" has a port, so it is never a service name.
        DialPlan.Target target = h.openziti$network() != null
            ? new DialPlan.Target(h.openziti$network(), h.openziti$identity())
            : DialPlan.unsaved(data.ip, h.openziti$identity());
        DialPlan.registerPing(host, target);
        DialPlan.setPingNotes(h::openziti$setPingNote);
    }

    /** After a failed ping: puts the mod's reason in place of Minecraft's message. Answers the reason, or null. */
    public static Component applyNote(ServerData data) {
        String note = ((NetworkHolder) data).openziti$pingNote();
        if (note == null) return null;
        Component text = Component.literal(note).withStyle(ChatFormatting.DARK_RED);
        data.motd = text;
        return text;
    }
}
