package org.openziti.minecraft.net;

import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.core.Filter.Result;
import org.apache.logging.log4j.core.impl.Log4jLogEvent;
import org.apache.logging.log4j.message.SimpleMessage;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.channels.AsynchronousCloseException;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CloseNoiseFilterTest {
    private final CloseNoiseFilter filter = new CloseNoiseFilter();

    private Result run(String logger, Level level, String msg, Throwable t) {
        return filter.filter(Log4jLogEvent.newBuilder().setLoggerName(logger).setLevel(level)
            .setMessage(new SimpleMessage(msg)).setThrown(t).build());
    }

    @Test
    void sdkClosedWarnIsDenied() {
        assertEquals(Result.DENY, run("ziti-conn[client/1]", Level.WARN, "closed", null));
    }

    @Test
    void dialCancelledByCloseIsDenied() {
        assertEquals(Result.DENY, run("ziti-conn[client/1]", Level.ERROR,
            " failed to connect: java.util.concurrent.CancellationException: close", null));
    }

    @Test
    void nettyTailLineForACloseExceptionIsDenied() {
        String m = "An exceptionCaught() event was fired, and it reached at the tail of the pipeline.";
        assertEquals(Result.DENY, run("io.netty.channel.DefaultChannelPipeline", Level.WARN, m,
            new AsynchronousCloseException()));
    }

    @Test
    void everythingElsePasses() {
        String m = "An exceptionCaught() event was fired, and it reached at the tail of the pipeline.";
        assertEquals(Result.NEUTRAL, run("io.netty.channel.DefaultChannelPipeline", Level.WARN, m,
            new IOException("boom")));
        assertEquals(Result.NEUTRAL, run("ziti-conn[client/1]", Level.WARN, "connection rejected: no terminators", null));
        assertEquals(Result.NEUTRAL, run("ziti-conn[client/1]", Level.ERROR, "failed to connect: java.io.IOException", null));
        assertEquals(Result.NEUTRAL, run("other", Level.WARN, "closed", null));
    }
}
