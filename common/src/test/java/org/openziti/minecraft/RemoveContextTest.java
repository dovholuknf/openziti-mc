package org.openziti.minecraft;

import org.junit.jupiter.api.Test;
import org.openziti.ZitiContext;

import java.lang.reflect.Proxy;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RemoveContextTest {

    /** A context taken out of the SDK is destroyed too, or it keeps retrying its controller. */
    @Test
    void removedContextIsDestroyed() {
        AtomicInteger destroyed = new AtomicInteger();
        ZitiContext ctx = (ZitiContext) Proxy.newProxyInstance(getClass().getClassLoader(),
            new Class<?>[] {ZitiContext.class}, (p, m, a) -> {
                if (m.getName().equals("destroy")) destroyed.incrementAndGet();
                return m.getName().equals("hashCode") ? 1 : m.getName().equals("equals") ? p == a[0] : null;
            });
        ContextRegistry.removeNow(ctx);
        assertEquals(1, destroyed.get());
    }
}
