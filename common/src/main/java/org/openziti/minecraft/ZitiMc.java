package org.openziti.minecraft;

import me.shedaniel.autoconfig.AutoConfig;
import me.shedaniel.autoconfig.ConfigHolder;
import me.shedaniel.autoconfig.serializer.GsonConfigSerializer;
import org.openziti.Ziti;
import org.openziti.ZitiContext;
import org.openziti.edge.model.DialBind;
import org.openziti.edge.model.ServiceDetail;
import org.openziti.minecraft.net.CachedSodiumLoader;
import org.openziti.minecraft.address.ZitiSocketAddress;
import org.openziti.minecraft.net.DialPlan;
import org.openziti.minecraft.config.ZitiMcConfig;
import org.openziti.minecraft.identity.FileIdentityProvider;
import org.openziti.minecraft.identity.IdentityFiles;
import org.openziti.minecraft.net.Network;
import org.openziti.minecraft.upgrade.Upgrade;
import org.openziti.minecraft.zrok2.Zrok2Client;
import org.openziti.minecraft.zrok2.Zrok2Environment;
import org.openziti.minecraft.zrok2.Zrok2Mode;
import org.openziti.minecraft.zrok2.Zrok2Tokens;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * Holds the mod's OpenZiti contexts. There are two kinds, used side by side:
 * <ul>
 *   <li>OpenZiti: one context per identity file the player chose (hosting, or per server entry);</li>
 *   <li>zrok: the identity of this computer's zrok2 environment.</li>
 * </ul>
 * The network is chosen per world (Open to LAN screen) and per server entry (Edit Server Info).
 */
public final class ZitiMc {
    public static final String MOD_ID = "openziti";
    public static final Logger LOG = LoggerFactory.getLogger("ziti-minecraft");

    /** How long to wait for a Ziti context to reach Active on first load. */
    private static final long WARMUP_TIMEOUT_NANOS = TimeUnit.SECONDS.toNanos(15);

    private static ConfigHolder<ZitiMcConfig> CONFIG_HOLDER;

    /** OpenZiti identities by absolute {@code .json} path. */
    private static final Map<Path, FileIdentityProvider> OPENZITI = new ConcurrentHashMap<>();
    private static final Map<Path, ZitiContext> OPENZITI_CONTEXTS = new ConcurrentHashMap<>();

    private static volatile FileIdentityProvider ZROK_IDENTITY;
    private static volatile ZitiContext ZROK_CONTEXT;

    /** Set once the zrok2 environment has been loaded or enabled. */
    private static volatile Zrok2Mode ZROK2;
    /** Last zrok2 failure, shown on the screens. */
    private static volatile String ZROK2_ERROR;
    /** Account token typed on a screen, held only until the environment is enabled. Never saved. */
    private static volatile String PENDING_ACCOUNT_TOKEN;
    /** Reserved share token this game is hosting, shown on the settings screen. */
    private static volatile String ZROK2_HOSTED_SHARE;
    /**
     * Users of each context: a hosted listener, or a connection from its dial until it closes.
     * A reload retires the zrok context, and a retired context is destroyed only when its last
     * user lets go. Both guarded by LEASE_LOCK, not ZitiMc.class, so a Netty thread closing a
     * connection never waits on a context warm-up. RETIRED is weak so it outlives the destroy
     * and a late lease on a destroyed context is refused.
     */
    private static final Object LEASE_LOCK = new Object();
    private static final Map<ZitiContext, Integer> LEASES = new java.util.HashMap<>();
    private static final Set<ZitiContext> RETIRED = java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>());
    /** Leases the hosted listener holds, released when it stops. */
    private static final java.util.List<ZitiContext> LISTENER_LEASES = new java.util.concurrent.CopyOnWriteArrayList<>();
    /** Network the Open to LAN screen chose for this game's integrated server. Null: use the config. */
    private static volatile HostPlan LAN_HOST;
    /** The network the running server listens on, from the start of its listener until it stops. */
    private static volatile Network HOSTING;

    /** Shows a hosting failure to the player; set by the client. */
    private static volatile java.util.function.Consumer<String> HOST_ERROR_SINK = m -> {};

    /** Shows a short, harmless note to the player; set by the client. */
    private static volatile java.util.function.Consumer<String> NOTICE_SINK = m -> {};

    private ZitiMc() {}

    private static volatile boolean NOTICE_SINK_SET;
    private static final java.util.List<String> NOTICES = new java.util.ArrayList<>();

    public static void setNoticeSink(java.util.function.Consumer<String> sink) {
        java.util.List<String> held;
        synchronized (NOTICES) {
            NOTICE_SINK = sink;
            NOTICE_SINK_SET = true;
            held = new java.util.ArrayList<>(NOTICES);
            NOTICES.clear();
        }
        held.forEach(ZitiMc::reportNotice);
    }

    /** Shown at once when a client screen is ready, else kept until the client sets its sink. */
    public static void reportNotice(String message) {
        synchronized (NOTICES) {
            if (!NOTICE_SINK_SET) {
                NOTICES.add(message);
                return;
            }
        }
        try {
            NOTICE_SINK.accept(message);
        } catch (Throwable t) {
            LOG.warn("Could not show notice: {}", t.toString());
        }
    }

    public static void setHostErrorSink(java.util.function.Consumer<String> sink) {
        HOST_ERROR_SINK = sink;
    }

    /** Shows a hosting notice (not an error) to the player; set by the client. */
    private static volatile java.util.function.Consumer<String> HOST_NOTICE_SINK = m -> {};

    public static void setHostNoticeSink(java.util.function.Consumer<String> sink) {
        HOST_NOTICE_SINK = sink;
    }

    /**
     * Marks an integrated server unpublished again, answering false when it is not the player's
     * open world; set by the client. Runs on the client thread, like vanilla's own publish.
     */
    private static volatile java.util.function.Predicate<net.minecraft.server.MinecraftServer> UNPUBLISH_SINK = s -> false;

    public static void setUnpublishSink(java.util.function.Predicate<net.minecraft.server.MinecraftServer> sink) {
        UNPUBLISH_SINK = sink;
    }

    /**
     * Undoes vanilla's publish after the Ziti listener failed, so Open to LAN or /publish can run
     * again. Answers false when {@code server} is no longer the player's open world.
     */
    public static boolean unpublish(net.minecraft.server.MinecraftServer server) {
        try {
            return UNPUBLISH_SINK.test(server);
        } catch (Throwable t) {
            LOG.warn("Could not mark the world unpublished: {}", t.toString());
            return true;
        }
    }

    /** Runs a task on the client thread; set by the client. Without a client it runs at once. */
    private static volatile java.util.function.Consumer<Runnable> CLIENT_THREAD = Runnable::run;

    public static void setClientThread(java.util.function.Consumer<Runnable> executor) {
        CLIENT_THREAD = executor;
    }

    /**
     * Queues a task on the client thread. Open to LAN binds the listener in the middle of
     * vanilla's publish on that thread, so the task runs only after vanilla has finished
     * publishing (port, LAN announcer, multiplayer scope) and can undo all of it.
     */
    public static void onClientThread(Runnable task) {
        CLIENT_THREAD.accept(task);
    }

    /** Counts Ziti listener starts and stops, so a late router answer only acts for its own listener. */
    private static final java.util.concurrent.atomic.AtomicLong LISTENER_ATTEMPTS = new java.util.concurrent.atomic.AtomicLong();

    /** A Ziti listener is starting: answers its attempt number. Any earlier attempt's late result is dropped. */
    public static long listenerStarting() {
        HOSTED_HOW_TO_JOIN = null;
        return LISTENER_ATTEMPTS.incrementAndGet();
    }

    /** Guards the publish bookkeeping below; a listener's late result waits on it. */
    private static final Object PUBLISH_LOCK = new Object();

    /** One publishServer call on one thread, and the overlay listener bound inside it, if any. */
    private static final class PublishCall {
        final net.minecraft.server.MinecraftServer server;
        long attempt;
        Runnable close;

        PublishCall(net.minecraft.server.MinecraftServer server) {
            this.server = server;
        }
    }

    /**
     * The publishServer call running now, or null: one publish at a time, its rollback included. Up to 26.1 vanilla
     * checks nothing itself, so Open to LAN and {@code /publish} could both get in, and the second bind would replace
     * the first listener while one call's rollback cleared the other's port and pinger.
     */
    private static PublishCall publishBusy;

    /**
     * The publishServer call running on this thread. Open to LAN publishes on the client thread and {@code /publish}
     * on the server thread, and both can run at once: each call answers only for the listener it bound itself.
     */
    private static final ThreadLocal<PublishCall> PUBLISH_CALL = new ThreadLocal<>();
    /** Attempts whose publishServer call has returned, and whether it published; only recent attempts are kept. */
    private static final java.util.NavigableMap<Long, Boolean> PUBLISH_RETURNED = new java.util.TreeMap<>();

    /**
     * Resets the publish state vanilla leaves behind when publishServer fails after its bind, answering whether it did;
     * set by the client. Up to 26.1 vanilla sets the port before its LAN pinger, so a failed pinger leaves the world
     * looking published and every retry is refused. 26.2 and later need nothing: the scope is set last.
     */
    private static volatile java.util.function.Predicate<net.minecraft.server.MinecraftServer> PUBLISH_FAILED_SINK = s -> false;

    public static void setPublishFailedSink(java.util.function.Predicate<net.minecraft.server.MinecraftServer> sink) {
        PUBLISH_FAILED_SINK = sink;
    }

    /**
     * IntegratedServer.publishServer starts on this thread; answers false when it must answer false at once, without
     * running: another publish is still running, or the world is already published (what vanilla's callers check
     * first, and 26.2 checks itself). A call on this thread that threw instead of returning left its record behind:
     * it is finished now, as a refused publish.
     */
    public static boolean publishStarting(net.minecraft.server.MinecraftServer server) {
        PublishCall left = PUBLISH_CALL.get();
        PUBLISH_CALL.remove();
        if (left != null) {
            synchronized (PUBLISH_LOCK) {
                if (publishBusy == left) publishBusy = null;
            }
            if (left.attempt != 0) publishFinished(left, false, left.server);
        }
        PublishCall call = new PublishCall(server);
        synchronized (PUBLISH_LOCK) {
            // A record left by another world's server is stale.
            if (publishBusy != null && publishBusy.server == server) {
                LOG.warn("Refusing a publish while another one is still running");
                return false;
            }
            if (server.isPublished()) {
                LOG.info("Refusing a publish: the world is already published");
                return false;
            }
            publishBusy = call;
        }
        PUBLISH_CALL.set(call);
        return true;
    }

    /**
     * An overlay listener for {@code attempt} is bound inside the publishServer call on this thread; {@code close}
     * closes it if vanilla then refuses the publish.
     */
    public static void publishBound(long attempt, Runnable close) {
        PublishCall call = PUBLISH_CALL.get();
        if (call == null) {
            // Not inside publishServer: there is no publish to wait for.
            LOG.warn("A Ziti listener was bound outside a publish; treating it as published");
            PublishCall now = new PublishCall(null);
            now.attempt = attempt;
            publishFinished(now, true, null);
            return;
        }
        call.attempt = attempt;
        call.close = close;
    }

    /**
     * IntegratedServer.publishServer answered {@code ok} on this thread (the client thread for Open to LAN, the server
     * thread for {@code /publish}). A listener this call bound that vanilla then refused (its LAN pinger failed after
     * the bind) is closed and vanilla's half-made publish undone: the world is not published, so nobody may reach it
     * and the player may retry. A call that bound nothing, such as a {@code /publish} refused because the world is
     * already open, touches no listener.
     */
    public static void publishReturned(net.minecraft.server.MinecraftServer server, boolean ok) {
        PublishCall call = PUBLISH_CALL.get();
        PUBLISH_CALL.remove();
        if (call == null) return;
        try {
            // Before the next publish may start: the rollback is part of this one.
            if (call.attempt != 0) publishFinished(call, ok, server);
        } finally {
            synchronized (PUBLISH_LOCK) {
                if (publishBusy == call) publishBusy = null;
            }
        }
    }

    private static void publishFinished(PublishCall call, boolean ok, net.minecraft.server.MinecraftServer server) {
        long attempt = call.attempt;
        synchronized (PUBLISH_LOCK) {
            PUBLISH_RETURNED.put(attempt, ok);
            PUBLISH_RETURNED.headMap(attempt - 64).clear();
            PUBLISH_LOCK.notifyAll();
        }
        if (ok) return;
        LOG.warn("Minecraft did not finish publishing the world; closing its {} listener",
            HOSTING == null ? "Ziti" : HOSTING.hostLabel);
        if (call.close != null) call.close.run();
        if (isCurrentListener(attempt)) listenerStopped();
        if (server == null) return;
        try {
            if (PUBLISH_FAILED_SINK.test(server)) LOG.info("Reset the failed publish so the world can be opened again");
        } catch (Throwable t) {
            LOG.warn("Could not reset the failed publish: {}", t.toString());
        }
    }

    /**
     * Runs a listener's late result on the client thread once the publishServer call that bound it has returned, and
     * only while {@code attempt} is the current listener and vanilla published; otherwise runs {@code stale}. Waits
     * on the calling thread, with no deadline: a slow publish (zrok REST calls, a router) only delays the result, and a
     * stop or newer start ends the wait. No lock is held while the task runs.
     */
    public static void afterPublish(long attempt, Runnable task, Runnable stale) {
        boolean refused;
        synchronized (PUBLISH_LOCK) {
            while (!PUBLISH_RETURNED.containsKey(attempt) && isCurrentListener(attempt)) {
                try {
                    PUBLISH_LOCK.wait(100);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
            refused = !Boolean.TRUE.equals(PUBLISH_RETURNED.get(attempt));
        }
        onClientThread(() -> {
            if (!refused && isCurrentListener(attempt)) task.run();
            else stale.run();
        });
    }

    /** Whether {@code attempt} is still the listener running: no stop or newer start since. */
    public static boolean isCurrentListener(long attempt) {
        return LISTENER_ATTEMPTS.get() == attempt;
    }

    /** Tells the player their world is now open to friends, and how they join. */
    public static void reportHostReady(String message) {
        try {
            HOST_NOTICE_SINK.accept(message);
        } catch (Throwable t) {
            LOG.warn("Could not show hosting notice: {}", t.toString());
        }
    }

    /** Tells the player why the world could not be opened to friends. */
    public static void reportHostError(String message) {
        try {
            HOST_ERROR_SINK.accept(message);
        } catch (Throwable t) {
            LOG.warn("Could not show hosting error: {}", t.toString());
        }
    }

    public static void init() {
        LogSetup.attachFileAppender();
        // A 0.4.x install is backed up and upgraded once, before and after its config loads.
        boolean client = net.fabricmc.loader.api.FabricLoader.getInstance().getEnvironmentType()
            == net.fabricmc.api.EnvType.CLIENT;
        Upgrade.beforeConfigLoad(client);
        // An empty openziti.json (a write cut short) reads as null, which AutoConfig does not survive: it
        // starts on the defaults instead, like a corrupt one.
        CONFIG_HOLDER = AutoConfig.register(ZitiMcConfig.class, (definition, configClass) ->
            new GsonConfigSerializer<ZitiMcConfig>(definition, configClass) {
                @Override
                public ZitiMcConfig deserialize() throws SerializationException {
                    ZitiMcConfig loaded = super.deserialize();
                    return loaded != null ? loaded : createDefault();
                }

                // Registration saves too, before any upgrade check could stop it: written atomically, never in
                // place, and not at all while another game in this folder may be upgrading the file.
                @Override
                public void serialize(ZitiMcConfig config) throws SerializationException {
                    if (!Upgrade.configWritesAllowed()) {
                        LOG.warn("Not saving config/openziti.json at start-up: another game in this folder may be"
                            + " upgrading it");
                        CONFIG_WRITE_FAILED = true;
                        return;
                    }
                    try {
                        Upgrade.writeConfig(config);
                    } catch (IOException e) {
                        CONFIG_WRITE_FAILED = true;
                        throw new SerializationException(e);
                    }
                }
            });
        ZitiMcConfig cfg = CONFIG_HOLDER.getConfig();
        if (Upgrade.applyToConfig(cfg)) {
            Upgrade.afterConfigSaved(cfg, Upgrade.saveConfig(cfg));
        }
        Upgrade.endStartup();
        if (cfg.networkDebug) LogSetup.setSdkDebug(true);
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            Zrok2Mode z = ZROK2;
            if (z != null) z.releaseAll();
        }, "zrok2-release"));
        LOG.info("ziti-minecraft init: OpenZiti identity {}, zrok2 environment {} (mod log also at logs/openziti-mc.log)",
            cfg.identityPath, zrok2Root());

        // Hosting an encrypted service (every zrok share) makes a key pair right before its first
        // bind, which loads libsodium. Done during that bind, loading ran past the router wait and
        // hosting failed, so load it now, off the main thread. CachedSodiumLoader (a CryptoLoader
        // service) keeps the library in config/openziti/native; the SDK's own loader unzipped this
        // whole jar to a temp folder every launch, which took 11 to 23 s. The SDK's Crypto class is
        // not touched here: if its first load fails, the JVM marks it unusable until restart, so a
        // failure here must leave the first bind or dial free to try again; Crypto starts only after a load.
        Thread sodium = new Thread(() -> {
            long t0 = System.nanoTime();
            try {
                CachedSodiumLoader.preload();
                LOG.info("libsodium loaded in {} ms", TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - t0));
            } catch (Throwable t) {
                LOG.warn("libsodium warm-up failed; the first encrypted bind or dial loads it: {}", t.toString());
                return;
            }
            try {
                // Loaded, so Crypto's own load now only takes that instance and cannot fail on the library.
                Class.forName("org.openziti.crypto.Crypto", true, ZitiMc.class.getClassLoader());
            } catch (Throwable t) {
                LOG.warn("OpenZiti crypto warm-up failed: {}", t.toString());
            }
        }, "ziti-sodium-warmup");
        sodium.setDaemon(true);
        // The SDK finds CachedSodiumLoader with ServiceLoader, which searches this thread's context loader.
        sodium.setContextClassLoader(ZitiMc.class.getClassLoader());
        sodium.start();

        // Warm the contexts that can load without asking anything, so the first dial does not
        // race the SDK's controller authentication and service sync. Failures are not fatal.
        Thread warmUp = new Thread(() -> {
            if (Files.isRegularFile(Paths.get(cfg.identityPath)) && !IdentityFiles.isJwt(Paths.get(cfg.identityPath))) {
                try {
                    openZitiContext(null);
                    LOG.info("OpenZiti context warm-up complete");
                } catch (Throwable t) {
                    LOG.warn("OpenZiti context warm-up failed: {}", t.getMessage());
                }
            }
            if (zrok2Ready()) {
                try {
                    zrokContext();
                    LOG.info("zrok context warm-up complete");
                } catch (Throwable t) {
                    LOG.warn("zrok context warm-up failed: {}", t.getMessage());
                }
            }
        }, "ziti-warmup");
        warmUp.setDaemon(true);
        warmUp.start();
    }

    public static ZitiMcConfig config() {
        return CONFIG_HOLDER.getConfig();
    }

    /** Applies the "Network debug" setting: the Ziti SDK logs at DEBUG while it is on. */
    public static void applyNetworkDebug() {
        LogSetup.setSdkDebug(config().networkDebug);
    }

    /**
     * True when config/openziti.json on disk names this share. Cloth Config swallows a failed
     * save, so the recovery record of a new share is cleared only after reading the file back.
     */
    private static boolean savedShareNameOnDisk(String name) {
        try {
            Path f = net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir().resolve(MOD_ID + ".json");
            com.google.gson.JsonObject o = com.google.gson.JsonParser.parseString(Files.readString(f)).getAsJsonObject();
            return o.has("zrok2ShareName") && name.equals(o.get("zrok2ShareName").getAsString());
        } catch (Exception e) {
            LOG.warn("Could not read config/openziti.json back: {}", e.toString());
            return false;
        }
    }

    /** Set by the config serializer when a write failed or was held back; Cloth logs and swallows the error. */
    private static volatile boolean CONFIG_WRITE_FAILED;

    /** Saves the config; false when that failed. */
    public static boolean saveConfig() {
        // The one way to write config/openziti.json: the serializer truncates the file first, so two writers must
        // not overlap, and a write never runs halfway through a settings edit.
        synchronized (SETTINGS_LOCK) {
            return saveConfigLocked();
        }
    }

    private static boolean saveConfigLocked() {
        try {
            CONFIG_WRITE_FAILED = false;
            CONFIG_HOLDER.save();
            return !CONFIG_WRITE_FAILED;
        } catch (Throwable t) {
            LOG.error("Failed to save config/openziti.json", t);
            return false;
        }
    }

    // -- OpenZiti ------------------------------------------------------------------------

    /**
     * Makes {@code chosen} usable as an OpenZiti identity: a {@code .jwt} is enrolled and the
     * saved {@code .json} returned. Blocks on the network for a {@code .jwt}.
     */
    public static Path useIdentityFile(Path chosen) throws IOException {
        if (!Files.isRegularFile(chosen)) throw new IOException("Identity file not found: " + chosen);
        if (IdentityFiles.isJwt(chosen)) return IdentityFiles.enroll(chosen);
        return chosen;
    }

    /** The context for an OpenZiti identity file; null means the configured default. Blocks until Active. */
    public static ZitiContext openZitiContext(String identity) {
        String configured = identity == null || identity.isBlank() ? config().identityPath : identity;
        Path path = Paths.get(configured).toAbsolutePath().normalize();
        ZitiContext ctx = OPENZITI_CONTEXTS.get(path);
        if (ctx != null) return ctx;
        synchronized (OPENZITI) {
            ctx = OPENZITI_CONTEXTS.get(path);
            if (ctx != null) return ctx;
            try {
                if (IdentityFiles.isJwt(path)) {
                    Path json = useIdentityFile(path).toAbsolutePath().normalize();
                    if (identity == null || identity.isBlank()) {
                        config().identityPath = json.toString();
                        saveConfig();
                    }
                    path = json;
                }
                FileIdentityProvider p = OPENZITI.computeIfAbsent(path, FileIdentityProvider::new);
                ZitiContext loaded;
                try {
                    loaded = p.load();
                } catch (FileIdentityProvider.Refused refused) {
                    throw refused;
                } catch (IOException | RuntimeException e) {
                    // The SDK says "unsupported format" and the like, and its messages can quote the
                    // file: the log gets the exception's class only, the player the mod's words.
                    LOG.error("The OpenZiti SDK could not load identity {} ({})", path, e.getClass().getName());
                    throw new IOException(IdentityFiles.NOT_AN_IDENTITY);
                }
                activate(p, loaded);
                OPENZITI_CONTEXTS.put(path, loaded);
                return loaded;
            } catch (IOException ioe) {
                LOG.error("Failed to load OpenZiti identity {}: {}", path, ioe.getMessage());
                throw new RuntimeException(IdentityFiles.NOT_AN_IDENTITY.equals(ioe.getMessage())
                    ? ioe.getMessage() : "OpenZiti identity not available: " + ioe.getMessage(), ioe);
            }
        }
    }

    public static ZitiContext openZitiContextOrNull(String identity) {
        String configured = identity == null || identity.isBlank() ? config().identityPath : identity;
        return OPENZITI_CONTEXTS.get(Paths.get(configured).toAbsolutePath().normalize());
    }

    // -- zrok ----------------------------------------------------------------------------

    public static Path zrok2Root() {
        return Zrok2Environment.resolveRoot(config().zrok2Root);
    }

    /**
     * True when zrok can be used without asking for an account token: this computer has a
     * zrok2 environment, one was just enabled, or config/openziti.json holds a token to enable one.
     */
    public static boolean zrok2Ready() {
        return ZROK2 != null || Zrok2Environment.exists(zrok2Root()) || !config().zrok2AccountToken.isBlank();
    }

    /**
     * Keeps a zrok account token typed on a screen in memory, for enabling the environment the
     * next time zrok is used. Clears the last error so the next try is not refused.
     */
    public static void setPendingAccountToken(String token) {
        PENDING_ACCOUNT_TOKEN = token == null || token.isBlank() ? null : token.trim();
        if (PENDING_ACCOUNT_TOKEN != null) ZROK2_ERROR = null;
    }

    public static boolean hasPendingAccountToken() {
        return PENDING_ACCOUNT_TOKEN != null;
    }

    /** Loads (or enables) the zrok2 environment on first call. */
    public static Zrok2Mode zrok2() throws IOException {
        Zrok2Mode z = ZROK2;
        if (z != null) return z;
        synchronized (ZitiMc.class) {
            if (ZROK2 != null) return ZROK2;
            ZitiMcConfig cfg = config();
            String token = PENDING_ACCOUNT_TOKEN != null ? PENDING_ACCOUNT_TOKEN : cfg.zrok2AccountToken;
            try {
                Path root = zrok2Root();
                ZROK2 = Zrok2Mode.open(cfg.zrok2Root, token,
                    Zrok2Environment.resolveApiEndpoint(cfg.zrok2ApiEndpoint, root), IdentityFiles.dir(),
                    Zrok2Tokens.name(cfg.zrok2ShareName).isEmpty() ? "" : Zrok2Tokens.token(Zrok2Tokens.name(cfg.zrok2ShareName)));
                ZROK2_ERROR = null;
                String notice = ZROK2.cleanupNotice();
                if (notice != null) reportNotice(notice);
                PENDING_ACCOUNT_TOKEN = null;
                if (!cfg.zrok2AccountToken.isBlank()) {
                    // The environment now holds the token; do not keep a second copy in the mod config.
                    cfg.zrok2AccountToken = "";
                    saveConfig();
                    LOG.info("Removed the zrok2 account token from config/openziti.json; it lives in {}", root);
                }
            } catch (IOException e) {
                ZROK2_ERROR = e.getMessage();
                throw e;
            }
            return ZROK2;
        }
    }

    /** The context of the zrok2 environment's identity. Loads or enables the environment. Blocks until Active. */
    public static ZitiContext zrokContext() {
        ZitiContext ctx = ZROK_CONTEXT;
        if (ctx != null) return ctx;
        synchronized (ZitiMc.class) {
            if (ZROK_CONTEXT != null) return ZROK_CONTEXT;
            try {
                // Loads or enables the environment, so the identity file exists, and removes
                // this game's leftover accesses.
                Zrok2Mode z = zrok2();
                if (ZROK_IDENTITY == null) ZROK_IDENTITY = new FileIdentityProvider(z.environment().identityFile());
                ZitiContext loaded = ZROK_IDENTITY.load();
                activate(ZROK_IDENTITY, loaded);
                ZROK_CONTEXT = loaded;
            } catch (IOException ioe) {
                LOG.error("Failed to load the zrok2 environment's identity", ioe);
                throw new RuntimeException("zrok not available: " + ioe.getMessage(), ioe);
            }
            return ZROK_CONTEXT;
        }
    }

    public static ZitiContext zrokContextOrNull() {
        return ZROK_CONTEXT;
    }

    public static Zrok2Mode zrok2OrNull() {
        return ZROK2;
    }

    public static String zrok2Error() {
        return ZROK2_ERROR;
    }

    public static String zrok2HostedShare() {
        return ZROK2_HOSTED_SHARE;
    }

    /** Why the last zrok2 access to {@code shareToken} failed, while that still holds; else null. */
    public static String zrokAccessFailure(String shareToken) {
        Zrok2Mode z = ZROK2;
        return z == null ? null : z.accessFailureMessage(shareToken);
    }

    // -- Dial ----------------------------------------------------------------------------

    public static ZitiContext context(ZitiSocketAddress address) {
        return address.getNetwork() == Network.ZROK ? zrokContext() : openZitiContext(address.getIdentity());
    }

    /** The context for a dial, held until {@link #release} so a reload cannot destroy it under the connection. */
    public static ZitiContext leaseContext(ZitiSocketAddress address) {
        return lease(() -> context(address));
    }

    private static ZitiContext lease(java.util.function.Supplier<ZitiContext> current) {
        while (true) {
            ZitiContext ctx = current.get();
            synchronized (LEASE_LOCK) {
                // Retired between the lookup and here: take the replacement.
                if (RETIRED.contains(ctx)) continue;
                LEASES.merge(ctx, 1, Integer::sum);
                return ctx;
            }
        }
    }

    /** Lets go of a lease; a retired context is destroyed after its last one. */
    public static void release(ZitiContext ctx) {
        if (ctx == null) return;
        synchronized (LEASE_LOCK) {
            Integer n = LEASES.get(ctx);
            if (n == null) return;
            if (n > 1) {
                LEASES.put(ctx, n - 1);
                return;
            }
            LEASES.remove(ctx);
            if (!RETIRED.contains(ctx)) return;
        }
        LOG.info("Removing a retired zrok context: its last user is gone");
        removeContext(ctx);
    }

    /**
     * Removes a context from the SDK on a thread of its own, holding the lock that context
     * creation holds: the SDK adds and removes contexts on one list without locking, so a
     * removal racing a reload's new context could drop the new one from it. Never on the Netty
     * thread that closed the last connection.
     */
    private static void removeContext(ZitiContext ctx) {
        CONTEXT_REMOVER.execute(() -> {
            synchronized (FileIdentityProvider.SDK_LOCK) {
                Ziti.removeContext(ctx);
            }
        });
    }

    private static final java.util.concurrent.Executor CONTEXT_REMOVER =
        java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "ziti-context-remover");
            t.setDaemon(true);
            return t;
        });

    /**
     * Runs before a dial, on the connecting thread. For zrok, treats the service as a share
     * token and makes sure this environment holds an access to it. A new access means a new
     * dial policy, which the SDK would only see on its next poll (about 60s, longer than MC's
     * connect timeout), so the context is reloaded.
     *
     * @throws IllegalStateException when the name cannot be a share or zrok2 refuses the access,
     *                               with a message the connect screen shows instead of dialing
     */
    public static void prepareDial(ZitiSocketAddress address) {
        if (address.getNetwork() != Network.ZROK) return;
        String service = address.getServiceName();
        if (DialPlan.pingNotes() != null) {
            // A server-list ping never makes or removes a zrok2 access: only a join does. Loading
            // the environment removes this game's leftover accesses, so a ping only uses a context
            // that is already loaded and pings only a share it may already dial.
            ZitiContext loaded = ZROK_CONTEXT;
            if (loaded != null && !service.equals(ZROK2_HOSTED_SHARE) && canDialQuietly(loaded, service)) {
                return;
            }
            throw new IllegalStateException(NOT_PINGED);
        }
        // Already dialable, for example through an access made by the CLI: no new access needed.
        // A share this environment hosts is listed too, but for Bind only, so it still needs one.
        if (!service.equals(ZROK2_HOSTED_SHARE) && dialable(service)) {
            return;
        }
        if (!SHARE_TOKEN.matcher(service).matches()) {
            ZROK2_ERROR = "Not a share name: use lowercase letters, digits, dashes.";
            throw new IllegalStateException("'" + service + "' is not a zrok share name: share names are"
                + " 3 to 32 lowercase letters, digits and dashes");
        }
        Zrok2Mode z;
        try {
            z = zrok2();
        } catch (IOException e) {
            // Loading or enabling the environment failed (for example the account token was refused):
            // nothing to do with the host's friend list.
            LOG.warn("zrok2 not available for '{}': {}", service, e.getMessage());
            throw new IllegalStateException("zrok is not set up on this computer: " + e.getMessage());
        }
        boolean created;
        try {
            // Not dialable although this game made an access: the host may have remade the share,
            // which deleted every access to it. Make a new one.
            if (!service.equals(ZROK2_HOSTED_SHARE)) z.forgetStaleAccess(service);
            created = z.ensureAccess(service);
        } catch (Zrok2Client.Zrok2Exception e) {
            // zrok2 answered: dialing cannot work, so the join fails now with what zrok2 said.
            LOG.warn("zrok2 access to '{}' refused: {}", service, e.getMessage());
            if (e.explained()) {
                // The mod worked out which limit this is: show that, not the generic line for the status.
                ZROK2_ERROR = e.getMessage();
                throw new IllegalStateException(e.getMessage());
            }
            String[] why = refusal(e.status());
            ZROK2_ERROR = why[0];
            throw new IllegalStateException(why[1]);
        } catch (IOException e) {
            // No answer (network, timeout): an access made elsewhere may still let the dial through.
            ZROK2_ERROR = e.getMessage();
            LOG.warn("zrok2 access to '{}' failed; dialing anyway: {}", service, e.getMessage());
            return;
        }
        ZROK2_ERROR = null;
        if (created && !dialable(service)) {
            reloadZrokContext("new zrok2 access to '" + service + "'");
        }
    }

    /** What the server list shows for a zrok entry this game cannot dial yet. */
    public static final String NOT_PINGED = "Join once to see this world's status.";

    /** zrok2's rule for a private share token (util.IsValidShareToken in the zrok repo). */
    private static final java.util.regex.Pattern SHARE_TOKEN = java.util.regex.Pattern.compile("^[a-z0-9-]{3,32}$");

    /** A short line for the server screens and a full sentence for the join failure screen. */
    private static String[] refusal(int status) {
        return switch (status) {
            case 401, 403 -> new String[] {
                "No access to this share. Ask the host to add your email.",
                "The host has not allowed your zrok account to join this world. Ask them to add your"
                    + " zrok account's email to the world's friend list."};
            case 404 -> new String[] {
                "No zrok share has this name.",
                "No zrok share has this name. Check the Share Name with the host."};
            default -> new String[] {
                "zrok refused the join (HTTP " + status + ").",
                "zrok refused to let this game join (HTTP " + status + "). Try again later."};
        };
    }

    private static boolean dialable(String service) {
        try {
            return canDial(zrokContext(), service);
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static boolean canDialQuietly(ZitiContext ctx, String service) {
        try {
            return canDial(ctx, service);
        } catch (RuntimeException e) {
            return false;
        }
    }

    /**
     * True when the context may dial the service. Listed is not enough: a share that this zrok
     * environment owns is listed for Bind (another game on the same machine may be hosting it),
     * and dialing it without an access fails with COULD_NOT_VALIDATE.
     */
    private static boolean canDial(ZitiContext ctx, String service) {
        ServiceDetail s = ctx.getService(service);
        return s != null && s.getPermissions() != null && s.getPermissions().contains(DialBind.DIAL);
    }

    // -- Host ----------------------------------------------------------------------------

    /**
     * Set by the Open to LAN screen for the next integrated server listener only. The bind
     * takes it, and a server stop clears it, so a choice never carries over to another world,
     * to {@code /publish}, or past a cancelled or failed start.
     */
    public static void setLanHost(Network network) {
        setLanHost(network, null);
    }

    /** As {@link #setLanHost(Network)}, with the service {@link #prepareHost} answered for this start. */
    public static void setLanHost(Network network, String preparedService) {
        LAN_HOST = network == null ? null : new HostPlan(network, preparedService);
    }

    /** What the hosted world's chat line says, while a Ziti listener is up. */
    private static volatile String HOSTED_HOW_TO_JOIN;

    public static String hostedHowToJoin() {
        return HOSTED_HOW_TO_JOIN;
    }

    /**
     * The line that tells the host how friends join, saying who may join a zrok share: anyone, or
     * approved zrok accounts. Never the emails: chat and broadcast lines go
     * to latest.log and, on a server, to every player. Kept for the chat line until the listener stops.
     */
    public static String howToJoin(Network network, String service) {
        return network == Network.ZROK ? zrokHowToJoin(service)
            : "OpenZiti: hosting service '" + service + "'. Friends add a server with Network: OpenZiti"
                + " and Service Name: " + service;
    }

    /** Sets the line the publish message shows, until the listener stops. */
    public static void setHostedHowToJoin(String line) {
        HOSTED_HOW_TO_JOIN = line;
    }

    private static String zrokHowToJoin(String service) {
        // Not a count of the settings' friends: grants added with the zrok2 CLI or web console are
        // kept on a closed share, and the mod does not know them. zrok2 removes a grant but not an access
        // already made, which keeps working until the share is remade.
        String who = config().zrok2ShareOpen ? "Any zrok account can join."
            : "Closed share. Only approved zrok accounts can make a new access; anyone taken off keeps an access"
                + " they already made until the share is remade.";
        return "zrok: hosting share '" + service + "'. Friends add a server with Network: zrok and Share Name: "
            + Zrok2Tokens.name(service) + ". " + who;
    }

    /**
     * Does the slow part of hosting ahead of the listener, off the render thread: reserves or
     * checks the zrok share (REST calls) and loads the context. Answers the service but saves
     * nothing: the caller passes it to {@link #commitHost} on the client thread, and then to
     * {@link #setLanHost(Network, String)} for its own start only; the listener then only binds.
     */
    public static String prepareHost(Network network, HostRequest request) throws IOException {
        String service = reserveService(network, request);
        if (network == Network.ZROK) zrokContext();
        else openZitiContext(null);
        return service;
    }

    /**
     * The share settings one host start asked for, taken when the player pressed Start (or when
     * a listener picks its own service). Only the latest request reaches zrok2 or saves what it
     * answered, so a cancelled start cannot put its friend list on a later start's share or write
     * its share name over a later one's.
     */
    public record HostRequest(long id, String serviceName, String shareName, boolean open,
                              List<String> grants, boolean remakeShare, String remakeConfirmed) {}

    /** A host start that a later one replaced, or whose screen was closed. Not an error to show. */
    public static final class SupersededException extends IOException {
        public SupersededException() {
            super("a later host start replaced this one");
        }
    }

    private static final java.util.concurrent.atomic.AtomicLong HOST_REQUESTS = new java.util.concurrent.atomic.AtomicLong();
    /** One share reserve or remake at a time: each reads and saves the share settings. */
    private static final Object SHARE_LOCK = new Object();
    /**
     * Held, briefly, by whatever edits the share settings: a screen saving what the player chose,
     * a request taking its snapshot, and {@link #commitHost} writing what zrok2 answered. Never
     * held across a REST call.
     */
    public static final Object SETTINGS_LOCK = new Object();
    /**
     * A share made for a start with no share name whose result was then dropped (a later start, a
     * closed screen, a failed context load). The next start with no name takes it instead of making
     * another.
     */
    private static final java.util.concurrent.atomic.AtomicReference<UnclaimedShare> UNCLAIMED_RANDOM_SHARE =
        new java.util.concurrent.atomic.AtomicReference<>();

    /** A random share no start has kept, and whether it was made open. */
    private record UnclaimedShare(String token, boolean open) {}

    /** Takes the settings for a new host start; it becomes the latest request. */
    public static HostRequest hostRequest() {
        synchronized (SETTINGS_LOCK) {
            ZitiMcConfig cfg = config();
            return new HostRequest(HOST_REQUESTS.incrementAndGet(), cfg.serviceName, cfg.zrok2ShareName,
                cfg.zrok2ShareOpen, cfg.zrok2AccessGrants == null ? List.of() : List.copyOf(cfg.zrok2AccessGrants),
                cfg.zrok2RemakeShare, cfg.zrok2RemakeConfirmed);
        }
    }

    /** Whether no later start has replaced {@code request} and its screen has not given it up. */
    public static boolean isLatest(HostRequest request) {
        return request.id() == HOST_REQUESTS.get();
    }

    /**
     * The share settings changed outside a start (Mod Menu): a start still running was asked for the old settings, so
     * it must send zrok2 nothing more, and its result is not saved. Call with {@link #SETTINGS_LOCK} held.
     */
    public static void shareSettingsChanged() {
        HOST_REQUESTS.incrementAndGet();
    }

    /** The player left the screen of a start still preparing: it must not reach zrok2 or save anything. */
    public static void abandon(HostRequest request) {
        HOST_REQUESTS.compareAndSet(request.id(), request.id() + 1);
    }

    /** The network a listener hosts on, and the service a screen prepared for it (null: pick it now). */
    public record HostPlan(Network network, String preparedService) {}

    /** The service the plan's screen prepared, or {@link #hostServiceName} now. */
    public static String hostServiceName(HostPlan plan) throws IOException {
        return plan.preparedService() != null ? plan.preparedService() : hostServiceName(plan.network());
    }

    /**
     * The network a server listens on. A dedicated server, an integrated server on a
     * Minecraft version without the mod's Open to LAN screen, and {@code /publish} follow
     * {@code serverEnabled} and {@code serverNetwork} (else {@code zrok2Mode}) in the config.
     */
    public static HostPlan hostPlan(boolean dedicated) {
        HostPlan lan;
        synchronized (ZitiMc.class) {
            lan = LAN_HOST;
            LAN_HOST = null;
        }
        if (!dedicated && lan != null) return lan;
        ZitiMcConfig cfg = config();
        if (!cfg.serverEnabled) return new HostPlan(Network.INTERNET, null);
        return new HostPlan(serverNetwork(cfg), null);
    }

    /** OpenZiti or zrok: the network a server hosts on when {@code serverEnabled}. */
    public static Network serverNetwork(ZitiMcConfig cfg) {
        Network n = Network.fromId(cfg.serverNetwork);
        if (n == Network.OPENZITI || n == Network.ZROK) return n;
        return cfg.zrok2Mode ? Network.ZROK : Network.OPENZITI;
    }

    /** Set when a server's listener starts, with the network {@link #hostPlan} picked for it. */
    public static void setHosting(Network network) {
        HOSTING = network;
    }

    /**
     * True while a server in this game listens on zrok or OpenZiti only. Other mods that would
     * also publish the server (e4mc) check this, so the world is not reachable outside the overlay.
     */
    public static boolean hostingOnOverlay() {
        Network n = HOSTING;
        return n != null && n != Network.INTERNET;
    }

    /** The context a hosted listener binds on, held until {@link #listenerStopped}. */
    public static ZitiContext hostContext(Network network) {
        ZitiContext ctx = lease(() -> network == Network.ZROK ? zrokContext() : openZitiContext(null));
        LISTENER_LEASES.add(ctx);
        return ctx;
    }

    /**
     * Picks the service a hosted server binds, and saves it. For zrok this is the reserved share,
     * created on first use. The share token is {@code ozmc-} plus the configured name. With no name
     * configured, the mod makes one up and saves it so later starts reuse it. For OpenZiti it is
     * the configured service. Used by a listener with no prepared service (a dedicated server,
     * {@code /publish}), which runs where the settings are edited.
     */
    public static String hostServiceName(Network network) throws IOException {
        HostRequest request = hostRequest();
        String service = reserveService(network, request);
        if (network == Network.ZROK && !commitHost(request, service)) throw new SupersededException();
        return service;
    }

    /**
     * Reserves or checks the share {@code request} asked for, and answers its token; saves nothing.
     * A request that is no longer the latest when it gets the lock stops there, before any REST call.
     */
    private static String reserveService(Network network, HostRequest request) throws IOException {
        if (network != Network.ZROK) return request.serviceName();
        synchronized (SHARE_LOCK) {
            if (!isLatest(request)) throw new SupersededException();
            String name = Zrok2Tokens.name(request.shareName());
            boolean mayRemake = !name.isEmpty() && (request.remakeShare()
                || Zrok2Tokens.remakeKey(Zrok2Tokens.token(name), request.open()).equals(request.remakeConfirmed()));
            String token;
            // Checked again right before anything that deletes a share or changes its grants: the player
            // may have left the screen, or started again, while this request was looking the share up.
            java.util.function.BooleanSupplier wanted = () -> isLatest(request);
            // Loaded once: each zrok2() before it loads may send /enable, and the catch below must not send a second.
            Zrok2Mode z = zrok2();
            try {
                if (!name.isEmpty()) {
                    token = z.reserveShare(Zrok2Tokens.token(name), request.open(), request.grants(), mayRemake, wanted);
                } else if (UNCLAIMED_RANDOM_SHARE.get() != null) {
                    UnclaimedShare unclaimed = UNCLAIMED_RANDOM_SHARE.get();
                    // Nobody was ever told its name, so a start in the other mode may remake it: no friend loses access.
                    token = z.reserveShare(unclaimed.token(), request.open(), request.grants(),
                        unclaimed.open() != request.open(), wanted);
                } else {
                    token = z.reserveRandomShare(request.open(), request.grants(), wanted);
                }
                if (name.isEmpty()) UNCLAIMED_RANDOM_SHARE.set(new UnclaimedShare(token, request.open()));
            } catch (IOException e) {
                // A failed remake may have put a new service under the token; the next try must see it.
                if (z.lastReserveRemade()) reloadZrokContext("zrok2 share remake failed");
                throw e;
            }
            boolean remade = z.lastReserveRemade();
            // A remade share keeps its token but is a new service, so the context still holds the
            // deleted one under that name and every bind would fail with NOT_FOUND.
            if (remade || zrokContext().getService(token) == null) {
                reloadZrokContext("new zrok2 share '" + token + "'");
            }
            return token;
        }
    }

    /**
     * Saves the share a start reserved, on the thread that edits the settings (the client thread
     * for a screen), so nothing a later start saved in between is overwritten. Answers false, and
     * saves nothing, when a later start replaced {@code request} or its screen gave it up.
     */
    public static boolean commitHost(HostRequest request, String token) {
        synchronized (SETTINGS_LOCK) {
            return commitLocked(request, token);
        }
    }

    private static boolean commitLocked(HostRequest request, String token) {
        ZitiMcConfig cfg = config();
        // A screen may have saved new settings and not yet taken its request: those settings win too.
        if (!isLatest(request) || !java.util.Objects.equals(request.shareName(), cfg.zrok2ShareName)
                || request.open() != cfg.zrok2ShareOpen || request.remakeShare() != cfg.zrok2RemakeShare
                || !java.util.Objects.equals(request.remakeConfirmed(), cfg.zrok2RemakeConfirmed)
                || !request.grants().equals(cfg.zrok2AccessGrants == null ? List.of() : cfg.zrok2AccessGrants)) {
            LOG.info("A later host start replaced this one; not saving share '{}'", Zrok2Tokens.name(token));
            return false;
        }
        UNCLAIMED_RANDOM_SHARE.getAndUpdate(u -> u != null && u.token().equals(token) ? null : u);
        String savedName = Zrok2Tokens.name(token);
        if (!savedName.equals(cfg.zrok2ShareName) || cfg.zrok2RemakeShare || !cfg.zrok2RemakeConfirmed.isEmpty()) {
            cfg.zrok2ShareName = savedName;
            cfg.zrok2RemakeShare = false;
            cfg.zrok2RemakeConfirmed = "";
            // Only a share the config now names is safe from the start-up cleanup.
            if (saveConfig() && savedShareNameOnDisk(savedName)) {
                LOG.info("Saved reserved zrok2 share name '{}' (token '{}') to config", savedName, token);
                confirmShare(token);
            }
        } else if (savedShareNameOnDisk(savedName)) {
            confirmShare(token);
        }
        ZROK2_HOSTED_SHARE = token;
        return true;
    }

    /** Clears the recovery record of a share the config now names. reserveService loaded zrok2 already. */
    private static void confirmShare(String token) {
        Zrok2Mode z = ZROK2;
        if (z != null) z.confirmShare(token);
    }

    /** Called when the server stops listening. A reserved zrok2 share stays for next time. */
    public static void listenerStopped() {
        LISTENER_ATTEMPTS.incrementAndGet();
        HOSTED_HOW_TO_JOIN = null;
        for (ZitiContext ctx : LISTENER_LEASES) {
            LISTENER_LEASES.remove(ctx);
            release(ctx);
        }
        org.openziti.minecraft.net.ConnectionInfo.hostStopped();
        ZROK2_HOSTED_SHARE = null;
        LAN_HOST = null;
        // Also ends voice chat's loopback-only filter (VoiceHost.overlayOnly reads it).
        HOSTING = null;
    }

    /**
     * Replaces the zrok context with a new one, which fetches the service list at once. The
     * old context is retired, and removed once no listener or connection uses it.
     */
    private static void reloadZrokContext(String reason) {
        synchronized (ZitiMc.class) {
            ZitiContext old = ZROK_CONTEXT;
            ZROK_CONTEXT = null;
            if (ZROK_IDENTITY != null) ZROK_IDENTITY.invalidate();
            LOG.info("Reloading zrok context: {}", reason);
            if (old != null) {
                boolean inUse;
                synchronized (LEASE_LOCK) {
                    RETIRED.add(old);
                    inUse = LEASES.containsKey(old);
                }
                if (inUse) {
                    LOG.info("Keeping the previous zrok context until its listener or connections close");
                } else {
                    removeContext(old);
                }
            }
            zrokContext();
        }
    }

    /**
     * Waits for {@code ctx}, which {@code provider} just loaded, to become Active. A context in
     * a terminal state is no use: it is taken out of the SDK and the provider forgets it, so the
     * next try loads a fresh one and no reload leaves it behind with nothing pointing at it.
     */
    private static void activate(FileIdentityProvider provider, ZitiContext ctx) {
        try {
            waitForActive(ctx);
        } catch (RuntimeException e) {
            provider.invalidate();
            removeContext(ctx);
            throw e;
        }
    }

    /** Set when the last warm-up gave up before the context was Active (the controller is not answering). */
    private static volatile String warmupProblem;

    /** Why the last context never became Active, or null. A bind that fails after this is a controller problem. */
    public static String warmupProblem() {
        return warmupProblem;
    }

    private static void waitForActive(ZitiContext ctx) {
        warmupProblem = null;
        long deadline = System.nanoTime() + WARMUP_TIMEOUT_NANOS;
        while (System.nanoTime() < deadline) {
            ZitiContext.Status status = ctx.getStatus();
            if (status instanceof ZitiContext.Status.Active) {
                LOG.info("Ziti context active");
                warmupProblem = null;
                return;
            }
            if (status instanceof ZitiContext.Status.NotAuthorized
                    || status instanceof ZitiContext.Status.Unavailable
                    || status instanceof ZitiContext.Status.Disabled) {
                throw new RuntimeException(status instanceof ZitiContext.Status.NotAuthorized
                    ? "the OpenZiti controller did not accept the identity (" + status + ")"
                    : "cannot reach the OpenZiti controller (" + status + "). Check the identity and the network");
            }
            try {
                Thread.sleep(100);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                return;
            }
        }
        LOG.warn("Ziti context did not reach Active within 15s; current status={}, dials may fail",
            ctx.getStatus());
        warmupProblem = String.valueOf(ctx.getStatus());
    }
}
