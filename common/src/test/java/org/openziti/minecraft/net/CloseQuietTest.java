package org.openziti.minecraft.net;

import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.embedded.EmbeddedChannel;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.channels.AsynchronousCloseException;
import java.nio.channels.ClosedChannelException;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class CloseQuietTest {

    /** Stands in for the pipeline tail: records what reaches it. */
    private static final class Tail extends ChannelInboundHandlerAdapter {
        final List<Throwable> seen = new ArrayList<>();

        @Override
        public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) {
            seen.add(cause);
        }
    }

    private static EmbeddedChannel active(Tail tail) {
        return new EmbeddedChannel(new CloseQuiet(), tail);
    }

    /** Not active: how a closed channel looks to the handler, with its pipeline still in place. */
    private static EmbeddedChannel inactive(Tail tail) {
        EmbeddedChannel ch = new EmbeddedChannel(new CloseQuiet(), tail) {
            @Override
            public boolean isActive() {
                return false;
            }
        };
        return ch;
    }

    @Test
    void closeExceptionsAfterOurCloseAreSwallowed() {
        Tail tail = new Tail();
        EmbeddedChannel ch = inactive(tail);
        ch.pipeline().fireExceptionCaught(new AsynchronousCloseException());
        ch.pipeline().fireExceptionCaught(new ClosedChannelException());
        assertTrue(tail.seen.isEmpty());
    }

    /** The SDK fails its pending read inside close(), while the channel still reports active. */
    @Test
    void closeExceptionDuringOurOwnCloseIsSwallowedEvenWhileActive() {
        Tail tail = new Tail();
        EmbeddedChannel ch = new EmbeddedChannel(new CloseQuiet(), tail) {
            @Override
            protected void doClose() throws Exception {
                pipeline().fireExceptionCaught(new java.io.UncheckedIOException(new AsynchronousCloseException()));
                assertTrue(isActive());
                super.doClose();
            }
        };
        ch.close();
        assertTrue(tail.seen.isEmpty());
    }

    @Test
    void closeExceptionOnAnOpenChannelAndOtherErrorsPass() {
        Tail onActive = new Tail();
        Tail onClosed = new Tail();
        active(onActive).pipeline().fireExceptionCaught(new AsynchronousCloseException());
        inactive(onClosed).pipeline().fireExceptionCaught(new IOException("boom"));
        assertEquals(1, onActive.seen.size());
        assertEquals(1, onClosed.seen.size());
    }

    @Test
    void pingOfAnEntryWithNoNetworkIsSkippedAndExplained() {
        List<String> notes = new ArrayList<>();
        DialPlan.setPingNotes(notes::add);
        try {
            assertTrue(DialPlan.skipPing(DialPlan.unsaved("myserver", null)));
            assertEquals(List.of(DialPlan.NO_NETWORK), notes);
            assertFalse(DialPlan.skipPing(DialPlan.unsaved("play.example.net", null)));
        } finally {
            DialPlan.setPingNotes(null);
        }
        assertFalse(DialPlan.skipPing(DialPlan.unsaved("myserver", null)));
    }
}
