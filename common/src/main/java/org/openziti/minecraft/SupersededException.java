package org.openziti.minecraft;

import java.io.IOException;

/** A host start that a later one replaced, or whose screen was closed. Not an error to show. */
public final class SupersededException extends IOException {
    public SupersededException() {
        super("a later host start replaced this one");
    }
}
