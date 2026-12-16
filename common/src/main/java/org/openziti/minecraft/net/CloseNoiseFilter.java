package org.openziti.minecraft.net;

import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.Marker;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.filter.AbstractFilter;
import org.apache.logging.log4j.message.Message;
import org.openziti.minecraft.ModLog;

import java.nio.channels.AsynchronousCloseException;
import java.nio.channels.ClosedChannelException;

/**
 * Demotes three log lines that a closed Ziti channel prints, none of them a problem:
 * <ul>
 * <li>the SDK's WARN "closed" (logger {@code ziti-conn[...]}) when a pending read is cancelled by the close;</li>
 * <li>the SDK's ERROR "failed to connect: ... CancellationException: close" when a dial is cancelled by the close
 *     (after a "has no terminators" rejection, say);</li>
 * <li>Netty's WARN "An exceptionCaught() event was fired, and it reached at the tail of the pipeline" for the
 *     {@link AsynchronousCloseException} the SDK fails that read with. The SDK delivers it from a worker thread after
 *     Netty has torn the pipeline down, so no handler is left to catch it (not even {@link CloseQuiet}).</li>
 * </ul>
 * Each goes to the mod's DEBUG log instead. Attached by {@code LogSetup} to the root logger config and every appender,
 * because the SDK's logger names ({@code ziti-conn[<identity>/<id>]}) are not under any package and vary per channel.
 */
public final class CloseNoiseFilter extends AbstractFilter {

    /**
     * Attaches one filter to every appender of {@code config}. A filter on the configuration itself is not enough:
     * Log4j2 only offers it the parameterised pre-check, not the finished event the SDK's lines arrive as.
     */
    public static void install(org.apache.logging.log4j.core.config.Configuration config) {
        CloseNoiseFilter filter = new CloseNoiseFilter();
        for (var appender : config.getAppenders().values()) {
            if (appender instanceof org.apache.logging.log4j.core.filter.Filterable f) f.addFilter(filter);
        }
    }

    private static final String TAIL = "reached at the tail of the pipeline";

    @Override
    public Result filter(LogEvent event) {
        if (event == null || event.getMessage() == null) return Result.NEUTRAL;
        return check(event.getLoggerName(), event.getLevel(), event.getMessage().getFormattedMessage(),
            event.getThrown() != null ? event.getThrown() : event.getMessage().getThrowable());
    }

    @Override
    public Result filter(Logger logger, Level level, Marker marker, Message msg, Throwable t) {
        if (msg == null) return Result.NEUTRAL;
        return check(logger == null ? null : logger.getName(), level, msg.getFormattedMessage(),
            t != null ? t : msg.getThrowable());
    }

    @Override
    public Result filter(Logger logger, Level level, Marker marker, String msg, Object... params) {
        return Result.NEUTRAL;
    }

    private static Result check(String name, Level level, String msg, Throwable thrown) {
        if (name == null || msg == null || level == null) return Result.NEUTRAL;
        boolean sdk = name.startsWith("ziti-conn[");
        boolean demote =
            (sdk && level == Level.WARN && msg.equals("closed"))
            || (sdk && level == Level.ERROR && msg.contains("failed to connect")
                && msg.contains("CancellationException: close"))
            || (name.equals("io.netty.channel.DefaultChannelPipeline") && level == Level.WARN
                && msg.contains(TAIL) && isCloseException(thrown));
        if (!demote) return Result.NEUTRAL;
        ModLog.LOG.debug("{}: {}{}", name, msg, thrown == null ? "" : " (" + thrown.getClass().getSimpleName() + ")");
        return Result.DENY;
    }

    static boolean isCloseException(Throwable t) {
        for (int i = 0; t != null && i < 5; i++, t = t.getCause()) {
            if (t instanceof AsynchronousCloseException || t instanceof ClosedChannelException) return true;
        }
        return false;
    }
}
