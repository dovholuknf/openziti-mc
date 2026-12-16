package org.openziti.minecraft.zrok2;

import org.junit.jupiter.api.Test;
import org.openziti.minecraft.net.DialPlan;
import org.openziti.minecraft.net.Network;

import static org.junit.jupiter.api.Assertions.*;

class Zrok2TokensTest {

    /**
     * The hosting chat line says "Share Name: pt-g1a". The Edit Server screen stores token(name) as the address
     * (EditServerScreenMixin.zitimc$sync), and that address is what gets dialed as a zrok share.
     */
    @Test
    void shortShareNameReachesTheReservedShare() {
        assertEquals("ozmc-pt-g1a", Zrok2Tokens.token("pt-g1a"));
        assertEquals("pt-g1a", Zrok2Tokens.name("ozmc-pt-g1a"));
        assertEquals("ozmc-pt-g1a", Zrok2Tokens.token("ozmc-pt-g1a"));
        assertTrue(Zrok2Tokens.isToken(Zrok2Tokens.token("pt-g1a")));
        assertNull(Zrok2Tokens.problem("pt-g1a"));
        assertEquals(Network.ZROK, DialPlan.guess(Zrok2Tokens.token("pt-g1a")));
    }
}
