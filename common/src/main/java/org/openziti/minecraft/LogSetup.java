package org.openziti.minecraft;

import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.appender.FileAppender;
import org.apache.logging.log4j.core.config.Configuration;
import org.apache.logging.log4j.core.config.Configurator;
import org.apache.logging.log4j.core.config.LoggerConfig;
import org.apache.logging.log4j.core.layout.PatternLayout;

import java.nio.file.Files;
import java.nio.file.Paths;

/**
 * Attaches a Log4j2 file appender so OpenZiti MC's log output also lands in a
 * dedicated file at {@code logs/openziti-mc.log} (in addition to Minecraft's shared
 * {@code logs/latest.log}). Captures the mod's own logger plus the bundled Ziti SDK.
 */
final class LogSetup {
    private LogSetup() {}

    /** DEBUG for the Ziti SDK's logger while on, INFO otherwise. Takes effect at once. */
    static void setSdkDebug(boolean on) {
        try {
            Configurator.setLevel("org.openziti", on ? Level.DEBUG : Level.INFO);
        } catch (Exception | LinkageError t) {
            ZitiMc.LOG.warn("Could not change the Ziti SDK log level: {}", t.toString());
        }
    }

    static void attachFileAppender() {
        try {
            var logFile = org.openziti.minecraft.ModPaths.gameDir().resolve("logs").resolve("openziti-mc.log");
            Files.createDirectories(logFile.getParent());

            var ctx = (LoggerContext) LogManager.getContext(false);
            Configuration config = ctx.getConfiguration();

            PatternLayout layout = PatternLayout.newBuilder()
                .withConfiguration(config)
                .withPattern("[%d{yyyy-MM-dd HH:mm:ss.SSS}] [%thread/%level] [%logger] %msg%n%xEx")
                .build();

            FileAppender appender = FileAppender.newBuilder()
                .setName("OpenZitiMcFile")
                .withFileName(logFile.toString())
                .setLayout(layout)
                .setConfiguration(config)
                .build();
            appender.start();
            config.addAppender(appender);

            // additive=true so lines still bubble up to MC's root appenders -- the mod
            // log file is additional, not a replacement for latest.log.
            for (String loggerName : new String[]{"ziti-minecraft", "org.openziti"}) {
                // Keep a more verbose level set in a log4j2 config file (DEBUG, TRACE),
                // so -Dlog4j2.configurationFile can turn on SDK debugging.
                LoggerConfig existing = config.getLoggers().get(loggerName);
                Level level = Level.INFO;
                if (existing != null && existing.getLevel() != null
                        && existing.getLevel().isLessSpecificThan(Level.INFO)) {
                    level = existing.getLevel();
                }
                LoggerConfig lc = new LoggerConfig(loggerName, level, true);
                lc.addAppender(appender, null, null);
                config.addLogger(loggerName, lc);
            }
            org.openziti.minecraft.net.CloseNoiseFilter.install(config);
            ctx.updateLoggers();
        } catch (Exception | LinkageError t) {
            // Never crash the mod just because we couldn't open a log file.
            ZitiMc.LOG.error("Failed to attach openziti-mc.log file appender", t);
        }
    }
}
