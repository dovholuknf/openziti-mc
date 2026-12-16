package org.openziti.minecraft.screens;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class UpdateGateTest {

    /** G3: the slow refresh runs once for a screen that is only being drawn, and again only on a change. */
    @Test
    void refreshesOnChangeNotEveryFrame() {
        var gate = new UpdateGate();
        int runs = 0;
        for (int frame = 0; frame < 1000; frame++) if (gate.due(UpdateGate.mix(UpdateGate.mix(1, "svc"), true))) runs++;
        assertEquals(1, runs, "first frame only");
        assertTrue(gate.due(UpdateGate.mix(UpdateGate.mix(1, "svc2"), true)), "a typed character");
        assertFalse(gate.due(UpdateGate.mix(UpdateGate.mix(1, "svc2"), true)));
    }

    @Test
    void markDirtyForcesOneRefresh() {
        var gate = new UpdateGate();
        assertTrue(gate.due(7));
        assertFalse(gate.due(7));
        gate.markDirty();
        assertTrue(gate.due(7), "a picker finished its check");
        assertFalse(gate.due(7));
    }
}
