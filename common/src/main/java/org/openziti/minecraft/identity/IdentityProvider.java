package org.openziti.minecraft.identity;

import org.openziti.ZitiContext;

import java.io.IOException;

public interface IdentityProvider {
    /**
     * Load (or enroll-then-load) a Ziti context. Implementations must be idempotent --
     * repeated calls return the same context, not re-enroll.
     */
    ZitiContext load() throws IOException;

    /** Human-readable label for logs and UI. */
    String describe();

    /**
     * Drops the cached context so the next {@link #load()} builds a new one. The caller owns
     * the old context and must remove it.
     */
    void invalidate();
}
