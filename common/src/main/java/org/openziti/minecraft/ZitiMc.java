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
import org.openziti.minecraft.identity.JwtEnrollment;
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
    public static final Logger LOG = ModLog.LOG;

    /** How long to wait for a Ziti context to reach Active on first load. */
    private static final long WARMUP_TIMEOUT_NANOS = Timeouts.WARMUP.toNanos();

    private static ConfigHolder<ZitiMcConfig> CONFIG_HOLDER;

    /** OpenZiti identities by absolute {@code .json} path. */
    private static final Map<Path, FileIdentityProvider> OPENZITI = new ConcurrentHashMap<>();
    /** A load of one identity does not block another identity's. */
    private static final KeyedLocks<Path> OPENZITI_LOADS = new KeyedLocks<>();
    private static final Map<Path, ZitiContext> OPENZITI_CONTEXTS = new ConcurrentHashMap<>();

    /**
     * Serialises loading, enabling and reloading the one zrok environment and context, which may be held across zrok
     * REST calls and a warm-up. Nothing on the server or render thread takes it except a dial or host start that needs
     * the zrok context anyway.
     * <p>Lock order, outermost first: SHARE_LOCK, ZROK_LOCK (or one OpenZiti identity's KeyedLocks monitor),
     * SETTINGS_LOCK, ContextRegistry.LEASE_LOCK, FileIdentityProvider.SDK_LOCK. PUBLISH_LOCK and NOTICES are leaves: nothing else is
     * taken while holding them. Never take an earlier lock while holding a later one.
     */
    private static final Object ZROK_LOCK = new Object();

    private static volatile FileIdentityProvider ZROK_IDENTITY;
    private static volatile ZitiContext ZROK_CONTEXT;

    /** Set once the zrok2 environment has been loaded or enabled. */
    private static volatile Zrok2Mode ZROK2;
    /** Account token typed on a screen, held only until the environment is enabled. Never saved. */
    private static volatile String PENDING_ACCOUNT_TOKEN;
    /** Reserved share token this game is hosting, shown on the settings screen. */
    private static volatile String ZROK2_HOSTED_SHARE;
    /** Network the Open to LAN screen chose for this game's integrated server. Null: use the config. */
    private static final java.util.concurrent.atomic.AtomicReference<HostPlan> LAN_HOST =
        new java.util.concurrent.atomic.AtomicReference<>();
    /** What the network label of the running listener reads, for log lines. */
    static String hostingLabel() {
        Network n = HOSTING;
        return n == null ? "Ziti" : n.hostLabel;
    }

    /** The network the running server listens on, from the start of its listener until it stops. */
    private static volatile Network HOSTING;

    private ZitiMc() {}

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
            } catch (Exception | LinkageError t) {
                LOG.warn("libsodium warm-up failed; the first encrypted bind or dial loads it: {}", t.toString());
                return;
            }
            try {
                // Loaded, so Crypto's own load now only takes that instance and cannot fail on the library.
                Class.forName("org.openziti.crypto.Crypto", true, ZitiMc.class.getClassLoader());
            } catch (Exception | LinkageError t) {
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
            if (Files.isRegularFile(Paths.get(cfg.identityPath)) && !JwtEnrollment.isJwt(Paths.get(cfg.identityPath))) {
                try {
                    openZitiContext(null);
                    LOG.info("OpenZiti context warm-up complete");
                } catch (Exception | LinkageError t) {
                    LOG.warn("OpenZiti context warm-up failed: {}", t.getMessage());
                }
            }
            if (zrok2Ready()) {
                try {
                    zrokContext();
                    LOG.info("zrok context warm-up complete");
                } catch (Exception | LinkageError t) {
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
    static boolean savedShareNameOnDisk(String name) {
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
        } catch (Exception | LinkageError t) {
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
        if (JwtEnrollment.isJwt(chosen)) return JwtEnrollment.enroll(chosen);
        return chosen;
    }

    /** The context for an OpenZiti identity file; null means the configured default. Blocks until Active. */
    public static ZitiContext openZitiContext(String identity) {
        String configured = identity == null || identity.isBlank() ? config().identityPath : identity;
        Path path = Paths.get(configured).toAbsolutePath().normalize();
        ZitiContext ctx = OPENZITI_CONTEXTS.get(path);
        if (ctx != null) return ctx;
        boolean isDefault = identity == null || identity.isBlank();
        Path key = path;
        return OPENZITI_LOADS.with(key, () -> loadOpenZiti(key, isDefault));
    }

    /** Runs holding only {@code path}'s load lock: a slow enrollment or warm-up delays that identity alone. */
    private static ZitiContext loadOpenZiti(Path path, boolean isDefault) {
        ZitiContext ctx = OPENZITI_CONTEXTS.get(path);
        if (ctx != null) return ctx;
        try {
            if (JwtEnrollment.isJwt(path)) {
                Path json = useIdentityFile(path).toAbsolutePath().normalize();
                if (isDefault) {
                    config().identityPath = json.toString();
                    saveConfig();
                }
                // The enrolled file may be loading under its own key already: join that load.
                if (!json.equals(path)) return OPENZITI_LOADS.with(json, () -> loadOpenZiti(json, false));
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
                throw new FileIdentityProvider.Refused(IdentityFiles.NOT_AN_IDENTITY, true);
            }
            activate(p, loaded);
            OPENZITI_CONTEXTS.put(path, loaded);
            return loaded;
        } catch (IOException ioe) {
            LOG.error("Failed to load OpenZiti identity {}: {}", path, ioe.getMessage());
            throw new RuntimeException(ioe instanceof FileIdentityProvider.Refused r && r.notAnIdentity()
                ? ioe.getMessage() : "OpenZiti identity not available: " + ioe.getMessage(), ioe);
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
        if (PENDING_ACCOUNT_TOKEN != null) ZrokStatus.cleared();
    }

    /** Loads (or enables) the zrok2 environment on first call. */
    public static Zrok2Mode zrok2() throws IOException {
        Zrok2Mode z = ZROK2;
        if (z != null) return z;
        synchronized (ZROK_LOCK) {
            if (ZROK2 != null) return ZROK2;
            ZitiMcConfig cfg = config();
            String token = PENDING_ACCOUNT_TOKEN != null ? PENDING_ACCOUNT_TOKEN : cfg.zrok2AccountToken;
            try {
                Path root = zrok2Root();
                ZROK2 = Zrok2Mode.open(cfg.zrok2Root, token,
                    Zrok2Environment.resolveApiEndpoint(cfg.zrok2ApiEndpoint, root), IdentityFiles.dir(),
                    Zrok2Tokens.name(cfg.zrok2ShareName).isEmpty() ? "" : Zrok2Tokens.token(Zrok2Tokens.name(cfg.zrok2ShareName)));
                ZrokStatus.cleared();
                String notice = ZROK2.cleanupNotice();
                if (notice != null) ClientBridge.reportNotice(notice);
                PENDING_ACCOUNT_TOKEN = null;
                if (!cfg.zrok2AccountToken.isBlank()) {
                    // The environment now holds the token; do not keep a second copy in the mod config.
                    cfg.zrok2AccountToken = "";
                    saveConfig();
                    LOG.info("Removed the zrok2 account token from config/openziti.json; it lives in {}", root);
                }
            } catch (IOException e) {
                ZrokStatus.failed(e.getMessage());
                throw e;
            }
            return ZROK2;
        }
    }

    /** The context of the zrok2 environment's identity. Loads or enables the environment. Blocks until Active. */
    public static ZitiContext zrokContext() {
        ZitiContext ctx = ZROK_CONTEXT;
        if (ctx != null) return ctx;
        synchronized (ZROK_LOCK) {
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
        return ZrokStatus.lastError();
    }

    static void setHostedShare(String token) {
        ZROK2_HOSTED_SHARE = token;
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
        return ContextRegistry.lease(() -> context(address));
    }

    /** Lets go of a lease; a retired context is destroyed after its last one. */
    public static void release(ZitiContext ctx) {
        ContextRegistry.release(ctx);
    }

    /**
     * Runs before a dial, on the connecting thread; see {@link ZrokDial}.
     *
     * @throws DialRefusedException when the name cannot be a share or zrok2 refuses the access,
     *                              with a message the connect screen shows instead of dialing
     */
    public static void prepareDial(ZitiSocketAddress address) {
        ZrokDial.prepare(address);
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
        LAN_HOST.set(network == null ? null : new HostPlan(network, preparedService));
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
        String name = Zrok2Tokens.name(service);
        return "zrok: hosting share '" + name + "'. Friends add a server with Network: zrok and Share Name: "
            + name + ". " + who;
    }

    /**
     * Does the slow part of hosting ahead of the listener, off the render thread: reserves or
     * checks the zrok share (REST calls) and loads the context. Answers the service but saves
     * nothing: the caller passes it to {@link #commitHost} on the client thread, and then to
     * {@link #setLanHost(Network, String)} for its own start only; the listener then only binds.
     */
    public static String prepareHost(Network network, ShareHost.HostRequest request) throws IOException {
        String service = ShareHost.reserveService(network, request);
        if (network == Network.ZROK) zrokContext();
        else openZitiContext(null);
        return service;
    }

    /**
     * The failure a host start reports: wrappers that only carry another exception are looked through, by type. What
     * is left is a {@link SupersededException}, a {@link ShareRefusedException}, or some other fault.
     */
    public static Throwable hostFailureCause(Throwable t) {
        while (t.getCause() != null && (t instanceof java.util.concurrent.CompletionException
                || t instanceof java.util.concurrent.ExecutionException
                || t instanceof java.io.UncheckedIOException
                || t instanceof java.lang.reflect.InvocationTargetException
                || t instanceof java.lang.reflect.UndeclaredThrowableException)) {
            t = t.getCause();
        }
        return t;
    }

    /**
     * Held, briefly, by whatever edits the share settings: a screen saving what the player chose,
     * a request taking its snapshot, and {@link #commitHost} writing what zrok2 answered. Never
     * held across a REST call.
     */
    public static final Object SETTINGS_LOCK = new Object();

    /** Takes the settings for a new host start; it becomes the latest request. */
    public static ShareHost.HostRequest hostRequest() {
        return ShareHost.hostRequest();
    }

    /** Whether no later start has replaced {@code request} and its screen has not given it up. */
    public static boolean isLatest(ShareHost.HostRequest request) {
        return ShareHost.isLatest(request);
    }

    /**
     * The share settings changed outside a start (Mod Menu): a start still running was asked for the old settings, so
     * it must send zrok2 nothing more, and its result is not saved. Call with {@link #SETTINGS_LOCK} held.
     */
    public static void shareSettingsChanged() {
        ShareHost.shareSettingsChanged();
    }

    /** The player left the screen of a start still preparing: it must not reach zrok2 or save anything. */
    public static void abandon(ShareHost.HostRequest request) {
        ShareHost.abandon(request);
    }

    /** Saves the share a start reserved; see {@link ShareHost#commitHost}. */
    public static boolean commitHost(ShareHost.HostRequest request, String token) {
        return ShareHost.commitHost(request, token);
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
     * {@code serverEnabled} and {@code serverNetwork} in the config.
     */
    public static HostPlan hostPlan(boolean dedicated) {
        HostPlan lan = LAN_HOST.getAndSet(null);
        if (!dedicated && lan != null) return lan;
        ZitiMcConfig cfg = config();
        if (!cfg.serverEnabled) return new HostPlan(Network.INTERNET, null);
        return new HostPlan(serverNetwork(cfg), null);
    }

    /**
     * True when the next integrated-server publish hosts on zrok or OpenZiti, as {@link #hostPlan} will decide for it
     * (without consuming the plan). The overlay needs no TCP port and no LAN advert, so vanilla's port probe, which
     * opens a listening socket (a firewall prompt on Windows), is skipped.
     */
    public static boolean overlayPublishPlanned() {
        return overlayPublishPlanned(LAN_HOST.get(), config());
    }

    static boolean overlayPublishPlanned(HostPlan lan, ZitiMcConfig cfg) {
        Network n = lan != null ? lan.network() : cfg.serverEnabled ? serverNetwork(cfg) : Network.INTERNET;
        return n != Network.INTERNET;
    }

    /** OpenZiti or zrok: the network a server hosts on when {@code serverEnabled}. Blank {@code serverNetwork} follows the legacy {@code zrok2Mode}. */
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
        return ContextRegistry.leaseForListener(() -> network == Network.ZROK ? zrokContext() : openZitiContext(null));
    }

    /**
     * Picks the service a hosted server binds, and saves it. For zrok this is the reserved share,
     * created on first use. The share token is {@code ozmc-} plus the configured name. With no name
     * configured, the mod makes one up and saves it so later starts reuse it. For OpenZiti it is
     * the configured service. Used by a listener with no prepared service (a dedicated server,
     * {@code /publish}), which runs where the settings are edited.
     */
    public static String hostServiceName(Network network) throws IOException {
        ShareHost.HostRequest request = hostRequest();
        String service = ShareHost.reserveService(network, request);
        if (network == Network.ZROK && !commitHost(request, service)) throw new SupersededException();
        return service;
    }

    /** Called when the server stops listening. A reserved zrok2 share stays for next time. */
    public static void listenerStopped() {
        PublishTracker.listenerEnded();
        HOSTED_HOW_TO_JOIN = null;
        ContextRegistry.releaseListener();
        org.openziti.minecraft.net.ConnectionInfo.hostStopped();
        ZROK2_HOSTED_SHARE = null;
        LAN_HOST.set(null);
        // Also ends voice chat's loopback-only filter (VoiceHost.overlayOnly reads it).
        HOSTING = null;
    }

    /**
     * Replaces the zrok context with a new one, which fetches the service list at once. The
     * old context is retired, and removed once no listener or connection uses it.
     */
    static void reloadZrokContext(String reason) {
        synchronized (ZROK_LOCK) {
            ZitiContext old = ZROK_CONTEXT;
            ZROK_CONTEXT = null;
            if (ZROK_IDENTITY != null) ZROK_IDENTITY.invalidate();
            LOG.info("Reloading zrok context: {}", reason);
            if (old != null) ContextRegistry.retire(old);
            zrokContext();
        }
    }

    /**
     * Waits for {@code ctx}, which {@code provider} just loaded, to become Active. A context that is not
     * (a terminal state, or still not Active at the timeout) is no use: it is taken out of the SDK and the provider
     * forgets it, so the next try loads a fresh one and no reload leaves it behind with nothing pointing at it.
     */
    private static void activate(FileIdentityProvider provider, ZitiContext ctx) {
        try {
            waitForActive(ctx);
        } catch (RuntimeException e) {
            provider.invalidate();
            ContextRegistry.remove(ctx);
            throw e;
        }
    }

    /** Set when the last warm-up gave up before the context was Active (the controller is not answering). */
    private static volatile String warmupProblem;

    /** Why the last context never became Active, or null. A bind that fails after this is a controller problem. */
    public static String warmupProblem() {
        return warmupProblem;
    }

    /** The warm-up ran out of time, or was interrupted, before the context was Active. Never cached. */
    public static final class WarmupTimeoutException extends RuntimeException {
        WarmupTimeoutException(String message) {
            super(message);
        }
    }

    private static void waitForActive(ZitiContext ctx) {
        waitForActive(ctx::getStatus, WARMUP_TIMEOUT_NANOS);
    }

    /**
     * Returns once the status is Active. Throws on a terminal status and on {@link WarmupTimeoutException} (timeout
     * or interrupt), so a context that is not Active is never handed on to be cached.
     */
    static void waitForActive(java.util.function.Supplier<ZitiContext.Status> status, long timeoutNanos) {
        warmupProblem = null;
        long deadline = System.nanoTime() + timeoutNanos;
        while (System.nanoTime() < deadline) {
            ZitiContext.Status now = status.get();
            if (now instanceof ZitiContext.Status.Active) {
                LOG.info("Ziti context active");
                return;
            }
            if (now instanceof ZitiContext.Status.NotAuthorized
                    || now instanceof ZitiContext.Status.Unavailable
                    || now instanceof ZitiContext.Status.Disabled) {
                throw new RuntimeException(now instanceof ZitiContext.Status.NotAuthorized
                    ? "the OpenZiti controller did not accept the identity (" + now + ")"
                    : "cannot reach the OpenZiti controller (" + now + "). Check the identity and the network");
            }
            try {
                // The SDK context has no blocking wait for its status, so it is polled.
                Thread.sleep(Math.min(100, Math.max(1, TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime()))));
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                warmupProblem = String.valueOf(status.get());
                throw new WarmupTimeoutException("interrupted while waiting for the OpenZiti controller ("
                    + warmupProblem + ")");
            }
        }
        warmupProblem = String.valueOf(status.get());
        throw new WarmupTimeoutException("The OpenZiti controller did not answer within "
            + TimeUnit.NANOSECONDS.toSeconds(timeoutNanos) + "s (status " + warmupProblem
            + "). Check the identity and the network.");
    }
}
