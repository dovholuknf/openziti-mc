package org.openziti.minecraft;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * One monitor per key, so a slow load for one key (an enrollment, a 15 s warm-up) waits only for callers of the same
 * key and never for another key's. Locks are kept for the life of the process: the keys are a handful of identity files.
 */
final class KeyedLocks<K> {
    private final Map<K, Object> locks = new ConcurrentHashMap<>();

    <T> T with(K key, Supplier<T> body) {
        synchronized (locks.computeIfAbsent(key, k -> new Object())) {
            return body.get();
        }
    }
}
