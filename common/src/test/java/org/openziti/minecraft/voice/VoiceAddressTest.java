package org.openziti.minecraft.voice;

import io.netty.channel.embedded.EmbeddedChannel;
import org.junit.jupiter.api.Test;
import org.openziti.minecraft.address.ZitiSocketAddress;
import org.openziti.minecraft.net.Network;

import static org.junit.jupiter.api.Assertions.*;

class VoiceAddressTest {

    private static ZitiSocketAddress addr() {
        return new ZitiSocketAddress("svc", Network.OPENZITI, null);
    }

    /** F2: a server-list ping dialed after the play connection, and since closed, must not hide the play connection. */
    @Test
    void closedPingDoesNotHidePlayConnection() {
        EmbeddedChannel play = new EmbeddedChannel();
        EmbeddedChannel ping = new EmbeddedChannel();
        VoiceAddress.mark(play, addr());
        VoiceAddress.mark(ping, addr());
        ping.close();
        assertTrue(VoiceAddress.zitiConnectionOpen(play.isOpen() ? play : null));
        assertTrue(VoiceAddress.zitiConnectionOpen(null), "play unknown: the open dial counts");
        play.close();
        assertFalse(VoiceAddress.zitiConnectionOpen(null));
    }

    /** An open ping is not the play connection when the play connection is a known, non-Ziti channel. */
    @Test
    void openPingIsNotThePlayConnection() {
        EmbeddedChannel ping = new EmbeddedChannel();
        EmbeddedChannel tcp = new EmbeddedChannel();
        VoiceAddress.mark(ping, addr());
        assertFalse(VoiceAddress.zitiConnectionOpen(tcp));
        assertTrue(VoiceAddress.zitiConnectionOpen(ping));
        ping.close();
        tcp.close();
    }
}
