package org.openziti.minecraft.screens;

import me.shedaniel.autoconfig.ConfigHolder;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.openziti.minecraft.ZitiMc;
import org.openziti.minecraft.config.ZitiMcConfig;
import org.openziti.minecraft.net.Network;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/** G1: the slow part of a host start never runs on the thread that pressed Start (the render thread). */
class HostStartTest {
    private static ExecutorService client;
    private static Field holder;
    private static Object before;

    @BeforeAll
    static void config() throws Exception {
        holder = ZitiMc.class.getDeclaredField("CONFIG_HOLDER");
        holder.setAccessible(true);
        before = holder.get(null);
        ZitiMcConfig cfg = new ZitiMcConfig();
        cfg.identityPath = "does-not-exist/identity.json";
        holder.set(null, Proxy.newProxyInstance(ConfigHolder.class.getClassLoader(), new Class<?>[] {ConfigHolder.class},
            (p, m, a) -> m.getName().equals("getConfig") ? cfg : null));
        client = Executors.newSingleThreadExecutor(r -> new Thread(r, "fake-render-thread"));
    }

    @AfterAll
    static void restore() throws Exception {
        holder.set(null, before);
        client.shutdownNow();
    }

    @Test
    void beginReturnsAtOnceAndAnswersOnTheClientThread() throws Exception {
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<String> order = new AtomicReference<>("");
        AtomicReference<String> thread = new AtomicReference<>();
        // Held on the client thread until begin() has returned: if begin() prepared inline, it could not return.
        CountDownLatch pressStartReturned = new CountDownLatch(1);
        client.execute(() -> {
            HostStart.begin(Network.OPENZITI, client, new HostStart.Screen() {
                @Override public boolean stillShown() { return true; }
                @Override public void finished() { order.updateAndGet(s -> s + "finished,"); thread.set(Thread.currentThread().getName()); }
                @Override public void failed() { order.updateAndGet(s -> s + "failed"); done.countDown(); }
                @Override public void prepared() { order.updateAndGet(s -> s + "prepared"); done.countDown(); }
            });
            pressStartReturned.countDown();
        });
        assertTrue(pressStartReturned.await(5, TimeUnit.SECONDS));
        assertTrue(done.await(60, TimeUnit.SECONDS));
        assertEquals("fake-render-thread", thread.get());
        assertEquals("finished,failed", order.get(), "no identity file: reported once, on the client thread");
    }
}
