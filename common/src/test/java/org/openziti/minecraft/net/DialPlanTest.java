package org.openziti.minecraft.net;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class DialPlanTest {

    /** A saved entry with no network and a one-word address is refused; a dotted or ported address is plain TCP. */
    @Test
    void legacyOneWordEntryIsRefused() {
        assertEquals(DialPlan.NO_NETWORK, DialPlan.legacyRefusal("openziti-mc"));
        assertNull(DialPlan.legacyRefusal("play.example.net"));
        assertNull(DialPlan.legacyRefusal("openziti-mc:25565"));
    }
}
