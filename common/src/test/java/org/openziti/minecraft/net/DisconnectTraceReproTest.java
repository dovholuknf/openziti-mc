package org.openziti.minecraft.net;

import io.netty.bootstrap.Bootstrap;
import io.netty.bootstrap.ServerBootstrap;
import io.netty.buffer.ByteBuf;
import io.netty.channel.Channel;
import io.netty.channel.ChannelFuture;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.ChannelInitializer;
import io.netty.channel.nio.NioEventLoopGroup;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.appender.FileAppender;
import org.apache.logging.log4j.core.config.Configuration;
import org.apache.logging.log4j.core.layout.PatternLayout;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.openziti.Ziti;
import org.openziti.ZitiContext;
import org.openziti.ZitiAddress;
import org.openziti.netty.ZitiChannelFactory;
import org.openziti.netty.ZitiServerChannelFactory;

import java.io.File;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

/**
 * Not a unit test: a real client-to-server disconnect over a real OpenZiti network, wired the way the mod wires it
 * (CloseQuiet first in the pipeline, CloseNoiseFilter installed as LogSetup does, when OZMC_REPRO_FILTER is set).
 * Runs only when OZMC_REPRO_DIR names a directory holding host.json and client.json (enrolled identities that may
 * bind and dial the service named by OZMC_REPRO_SERVICE) and writes its log to $OZMC_REPRO_DIR/repro-<case>.log.
 */
class DisconnectTraceReproTest {

    private static Path dir() {
        String d = System.getenv("OZMC_REPRO_DIR");
        Assumptions.assumeTrue(d != null && !d.isEmpty(), "OZMC_REPRO_DIR not set");
        return Path.of(d);
    }

    private static FileAppender attach(Path log) {
        LoggerContext ctx = (LoggerContext) LogManager.getContext(false);
        Configuration config = ctx.getConfiguration();
        PatternLayout layout = PatternLayout.newBuilder().withConfiguration(config)
            .withPattern("[%d{HH:mm:ss.SSS}] [%thread/%level] [%logger]: %msg%n%xEx").build();
        FileAppender appender = FileAppender.newBuilder().setName("repro-" + log.getFileName())
            .withFileName(log.toString()).withAppend(false).setLayout(layout).setConfiguration(config).build();
        appender.start();
        config.addAppender(appender);
        config.getRootLogger().addAppender(appender, null, null);
        config.getRootLogger().setLevel(Level.INFO);
        // As LogSetup.attachFileAppender does.
        if (System.getenv("OZMC_REPRO_FILTER") != null) CloseNoiseFilter.install(config);
        ctx.updateLoggers();
        return appender;
    }

    private static final class Sink extends ChannelInboundHandlerAdapter {
        @Override
        public void channelRead(ChannelHandlerContext c, Object msg) {
            ((ByteBuf) msg).release();
        }
    }

    private static Channel client(ZitiContext ctx, NioEventLoopGroup group, String service) throws Exception {
        Bootstrap b = new Bootstrap().group(group).channelFactory(new ZitiChannelFactory(ctx))
            .handler(new ChannelInitializer<Channel>() {
                @Override
                protected void initChannel(Channel ch) {
                    ch.pipeline().addLast(new Sink());
                }
            });
        ChannelFuture connect = b.connect(new ZitiAddress.Dial(service));
        // ConnectionMixin.zitimc$swapConnect does this right after bootstrap.connect returns.
        connect.channel().pipeline().addFirst(new CloseQuiet());
        connect.await(30, TimeUnit.SECONDS);
        return connect.channel();
    }

    /** Case 1: a connected client disconnects while its read is suspended (what Minecraft's Disconnect does). */
    @Test
    void clientDisconnect() throws Exception {
        Path dir = dir();
        String service = System.getenv().getOrDefault("OZMC_REPRO_SERVICE", "repro-svc");
        FileAppender app = attach(dir.resolve("repro-disconnect-" + System.getenv().getOrDefault("OZMC_REPRO_TAG", "x") + ".log"));
        NioEventLoopGroup group = new NioEventLoopGroup(2);
        ZitiContext host = Ziti.newContext(dir.resolve("host.json").toFile(), new char[0]);
        ZitiContext cl = Ziti.newContext(dir.resolve("client.json").toFile(), new char[0]);
        try {
            ServerBootstrap sb = new ServerBootstrap().group(group)
                .channelFactory(new ZitiServerChannelFactory(host))
                .handler(new CloseQuiet())
                .childHandler(new ListenerChildren(new Sink()));
            Channel server = sb.bind(new ZitiAddress.Bind(service)).sync().channel();
            Thread.sleep(2000);
            Channel c = client(cl, group, service);
            LogManager.getLogger("repro").info("connected={} active={}", c.isActive(), c.isActive());
            Thread.sleep(2000);
            LogManager.getLogger("repro").info("CLIENT DISCONNECT NOW pipeline={}", c.pipeline().names());
            c.close().sync();
            LogManager.getLogger("repro").info("AFTER CLOSE pipeline={} registered={}", c.pipeline().names(), c.isRegistered());
            Thread.sleep(1000);
            LogManager.getLogger("repro").info("1s AFTER CLOSE pipeline={} registered={}", c.pipeline().names(), c.isRegistered());
            Thread.sleep(2000);
            server.close().sync();
        } finally {
            Thread.sleep(500);
            group.shutdownGracefully(0, 1, TimeUnit.SECONDS).sync();
            host.destroy();
            cl.destroy();
            app.stop();
        }
    }

    /** Case 2: dial a service nobody hosts ("has no terminators"). */
    @Test
    void dialWithNoTerminators() throws Exception {
        Path dir = dir();
        String service = System.getenv().getOrDefault("OZMC_REPRO_SERVICE", "repro-svc");
        FileAppender app = attach(dir.resolve("repro-noterm-" + System.getenv().getOrDefault("OZMC_REPRO_TAG", "x") + ".log"));
        NioEventLoopGroup group = new NioEventLoopGroup(2);
        ZitiContext cl = Ziti.newContext(new File(dir.toFile(), "client.json"), new char[0]);
        try {
            Thread.sleep(2000);
            LogManager.getLogger("repro").info("DIAL NOW (nobody hosts)");
            Channel c = client(cl, group, service);
            LogManager.getLogger("repro").info("dial finished, active={}", c.isActive());
            Thread.sleep(3000);
        } finally {
            group.shutdownGracefully(0, 1, TimeUnit.SECONDS).sync();
            cl.destroy();
            app.stop();
        }
    }
}
