package org.openziti.minecraft;

import org.junit.jupiter.api.Test;
import org.openziti.minecraft.net.Network;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class LockingTest {

    /** F4: hostPlan runs on the server thread and must not wait on a monitor a slow zrok call may hold. */
    @Test
    void hostPlanDoesNotTakeTheClassMonitor() throws Exception {
        ZitiMc.setLanHost(Network.OPENZITI, "svc");
        var got = new CompletableFuture<ZitiMc.HostPlan>();
        synchronized (ZitiMc.class) {
            new Thread(() -> got.complete(ZitiMc.hostPlan(false))).start();
            assertEquals("svc", got.get(3, TimeUnit.SECONDS).preparedService());
        }
    }

    /** F4: the LAN choice is taken exactly once, and a stop clears it. */
    @Test
    void lanChoiceIsConsumedOnce() {
        ZitiMc.setLanHost(Network.OPENZITI, "svc");
        assertEquals("svc", ZitiMc.hostPlan(false).preparedService());
        ZitiMc.setLanHost(Network.OPENZITI, "svc2");
        ZitiMc.listenerStopped();
        var plan = new AtomicReference<ZitiMc.HostPlan>();
        try {
            plan.set(ZitiMc.hostPlan(false));
        } catch (RuntimeException noConfigInATest) {
            return; // fell through to the config: the cleared choice was not returned
        }
        assertNotEquals("svc2", plan.get().preparedService());
    }

    /** F5: a publish that never reports ends the wait with the stale path, instead of hanging a thread for good. */
    @Test
    void afterPublishGivesUpAtItsDeadline() throws Exception {
        long attempt = PublishTracker.listenerStarting();
        var task = new AtomicBoolean();
        var stale = new CompletableFuture<Boolean>();
        long t0 = System.nanoTime();
        Thread t = new Thread(() -> PublishTracker.afterPublish(attempt, () -> task.set(true), () -> stale.complete(true),
            TimeUnit.MILLISECONDS.toNanos(300)));
        t.start();
        assertTrue(stale.get(5, TimeUnit.SECONDS));
        assertTrue(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - t0) >= 250, "waited for the deadline");
        assertFalse(task.get());
        t.join(1000);
        assertFalse(t.isAlive());
    }
}
