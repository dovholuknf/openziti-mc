package org.openziti.minecraft;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;

import static org.junit.jupiter.api.Assertions.*;

class HostFailureTest {

    /** F3: a superseded start is recognised by type, through the wrappers a future adds. */
    @Test
    void supersededIsFoundByType() {
        var s = new SupersededException();
        assertSame(s, ZitiMc.hostFailureCause(s));
        assertSame(s, ZitiMc.hostFailureCause(new CompletionException(s)));
        assertSame(s, ZitiMc.hostFailureCause(new ExecutionException(new CompletionException(s))));
    }

    /** R7: a refused share is its own type, so a dedicated server can log it and carry on. */
    @Test
    void refusedShareIsFoundByType() {
        var r = new ShareRefusedException("zrok2 share 'ozmc-x' was made outside this game");
        assertSame(r, ZitiMc.hostFailureCause(new CompletionException(r)));
        assertFalse(((Object) r) instanceof SupersededException);
    }

    /** No message sniffing: a plain runtime error whose message looks like a wrapped one is itself. */
    @Test
    void otherFailuresAreNotUnwrappedByTheirText() {
        var cause = new IOException("disk");
        var wrapper = new RuntimeException(cause.toString(), cause);
        assertSame(wrapper, ZitiMc.hostFailureCause(wrapper));
        var noCause = new CompletionException("x", null);
        assertSame(noCause, ZitiMc.hostFailureCause(noCause));
    }
}
