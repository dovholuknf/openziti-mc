package org.openziti.minecraft;

import org.junit.jupiter.api.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

class KeyedLocksTest {

    /** F4: one identity's slow load (an enrollment, a warm-up) does not hold up another identity's. */
    @Test
    void aSlowKeyDoesNotBlockAnotherKey() throws Exception {
        var locks = new KeyedLocks<String>();
        var inside = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        Thread slow = new Thread(() -> locks.with("a", () -> {
            inside.countDown();
            try { release.await(10, TimeUnit.SECONDS); } catch (InterruptedException ignored) { }
            return null;
        }));
        slow.start();
        try {
            assertTrue(inside.await(5, TimeUnit.SECONDS));
            var ran = new AtomicBoolean();
            Thread other = new Thread(() -> locks.with("b", () -> ran.getAndSet(true)));
            other.start();
            other.join(2000);
            assertTrue(ran.get(), "key b ran while key a was held");
        } finally {
            release.countDown();
            slow.join();
        }
    }

    @Test
    void theSameKeyIsSerialised() throws Exception {
        var locks = new KeyedLocks<String>();
        var inside = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        Thread first = new Thread(() -> locks.with("a", () -> {
            inside.countDown();
            try { release.await(10, TimeUnit.SECONDS); } catch (InterruptedException ignored) { }
            return null;
        }));
        first.start();
        try {
            assertTrue(inside.await(5, TimeUnit.SECONDS));
            var ran = new AtomicBoolean();
            Thread second = new Thread(() -> locks.with("a", () -> ran.getAndSet(true)));
            second.start();
            second.join(300);
            assertFalse(ran.get(), "same key waits");
            release.countDown();
            second.join(5000);
            assertTrue(ran.get());
        } finally {
            release.countDown();
            first.join();
        }
    }
}
