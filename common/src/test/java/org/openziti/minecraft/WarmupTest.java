package org.openziti.minecraft;

import org.junit.jupiter.api.Test;
import org.openziti.ZitiContext;

import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class WarmupTest {

    /** F1: a context that never becomes Active is an error, not a return that gets cached. */
    @Test
    void neverActiveThrowsATypedTimeout() {
        long t0 = System.nanoTime();
        var e = assertThrows(ZitiMc.WarmupTimeoutException.class,
            () -> ZitiMc.waitForActive(() -> ZitiContext.Status.Loading.INSTANCE, TimeUnit.MILLISECONDS.toNanos(300)));
        assertTrue(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - t0) >= 250, "waited out the timeout");
        assertNotNull(ZitiMc.warmupProblem());
        assertTrue(e.getMessage().contains("Loading"), e.getMessage());
    }

    @Test
    void activeReturnsAndClearsTheProblem() {
        assertDoesNotThrow(() -> ZitiMc.waitForActive(() -> ZitiContext.Status.Active.INSTANCE, 1_000_000_000L));
        assertNull(ZitiMc.warmupProblem());
    }

    @Test
    void interruptThrowsAndKeepsTheFlag() {
        Thread.currentThread().interrupt();
        try {
            assertThrows(ZitiMc.WarmupTimeoutException.class,
                () -> ZitiMc.waitForActive(() -> ZitiContext.Status.Loading.INSTANCE, 5_000_000_000L));
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
        }
    }
}
