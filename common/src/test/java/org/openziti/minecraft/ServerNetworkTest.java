package org.openziti.minecraft;

import org.junit.jupiter.api.Test;
import org.openziti.minecraft.config.ZitiMcConfig;
import org.openziti.minecraft.net.Network;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ServerNetworkTest {

    /** A 0.5.0 config with the legacy zrok2Mode and no serverNetwork still hosts on zrok; serverNetwork wins when set. */
    @Test
    void blankServerNetworkFollowsLegacyZrok2Mode() {
        var cfg = new ZitiMcConfig();
        assertEquals(Network.OPENZITI, ZitiMc.serverNetwork(cfg));
        cfg.zrok2Mode = true;
        assertEquals(Network.ZROK, ZitiMc.serverNetwork(cfg));
        cfg.serverNetwork = "openziti";
        assertEquals(Network.OPENZITI, ZitiMc.serverNetwork(cfg));
    }

    /** Hosting on zrok or OpenZiti skips vanilla's port probe; Internet and a disabled server keep it. */
    @Test
    void overlayPublishSkipsThePortProbe() {
        var cfg = new ZitiMcConfig();
        assertFalse(ZitiMc.overlayPublishPlanned(null, cfg));
        assertTrue(ZitiMc.overlayPublishPlanned(new ZitiMc.HostPlan(Network.ZROK, null), cfg));
        assertFalse(ZitiMc.overlayPublishPlanned(new ZitiMc.HostPlan(Network.INTERNET, null), cfg));
        cfg.serverEnabled = true;
        assertTrue(ZitiMc.overlayPublishPlanned(null, cfg));
    }
}
