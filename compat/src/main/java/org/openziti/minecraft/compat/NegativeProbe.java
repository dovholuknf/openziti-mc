package org.openziti.minecraft.compat;

import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsServer;
import net.fabricmc.loader.api.FabricLoader;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.cert.Certificate;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Offline failure scenarios (-Dopenziti.compat.negative=true), run on the dedicated server once it is up. Every
 * scenario feeds the mod something broken (a bad identity, a dead controller, a fake zrok API that refuses, a corrupt
 * config) and checks that the mod fails the way docs/NEGATIVE-TESTS.md says: a readable error, in bounded time, nothing
 * half written, no secret in the logs. Nothing here needs a real controller, router or zrok account.
 *
 * Results are named neg-<scenario> and carry the docs/NEGATIVE-TESTS.md row in the detail. The mod's classes are reached
 * through reflection, like the rest of this probe, so it compiles without the mod.
 */
final class NegativeProbe {
    private NegativeProbe() {}

    /** "true": the offline scenarios, once the server is up. "bindfail": a server whose overlay bind fails. */
    static boolean enabled() {
        return "true".equals(System.getProperty("openziti.compat.negative"));
    }

    static boolean client() {
        return "client".equals(System.getProperty("openziti.compat.negative"));
    }

    /** An identity file whose controller is not there, for the client-side scenarios. */
    static String deadIdentityJson() throws Exception {
        if (work == null) {
            work = FabricLoader.getInstance().getGameDir().resolve("negative");
            Files.createDirectories(work);
        }
        return Material.make().identityJson("https://127.0.0.1:1");
    }

    static boolean bindFail() {
        return "bindfail".equals(System.getProperty("openziti.compat.negative"));
    }

    private static final String ACCOUNT_TOKEN = "NEGSECRET-account-token-8f3a1c";
    private static final long BOUND_MS = 60_000;
    /** The mod's 15 s warm-up, and room for the load around it. */
    private static final long WARMUP_BOUND_MS = 25_000;

    private static Path work;
    private static final List<String> secrets = new ArrayList<>();
    /** Every message the mod put in an exception this probe saw; scanned for secrets at the end. */
    private static final List<String> seenMessages = new ArrayList<>();
    private static ExecutorService pool;

    static void run() {
        pool = Executors.newCachedThreadPool(r -> {
            Thread t = new Thread(r, "openziti-negative");
            t.setDaemon(true);
            return t;
        });
        try {
            work = FabricLoader.getInstance().getGameDir().resolve("negative");
            clean(work);
            Files.createDirectories(work);
            secrets.add(ACCOUNT_TOKEN);
            Material m = Material.make();
            section("identity", () -> identityScenarios(m));
            section("enroll", NegativeProbe::enrollScenarios);
            section("zrok", () -> zrokScenarios(m));
            section("config", NegativeProbe::configScenarios);
            section("two-instances", () -> twoInstances(m));
            section("secrets", () -> secretsInLogs(m));
        } catch (Exception | LinkageError t) {
            CompatChecks.record("neg-harness", false, CompatChecks.rootCause(t));
        } finally {
            pool.shutdownNow();
        }
    }

    private interface Body {
        void run() throws Exception;
    }

    /** One group of scenarios; a harness failure in it fails only that group. */
    private static void section(String name, Body body) {
        try {
            body.run();
        } catch (Exception | LinkageError t) {
            CompatChecks.record("neg-harness-" + name, false, CompatChecks.rootCause(t));
        }
    }

    // ---- 2.3 / 8.1 bind fails on a dedicated server -----------------------------------------------------------

    /**
     * Runs from SERVER_STARTING, before the dedicated server opens its port: the config says to host on OpenZiti
     * with an identity whose controller is not there, so the overlay bind cannot succeed. A watcher then connects to
     * the Minecraft port every 100 ms. Expected: the server does not come up, nothing is left listening, and (the
     * strict reading of "plain TCP never open on overlay hosting") the port was never open meanwhile.
     */
    static void bindFailSetUp() {
        try {
            work = FabricLoader.getInstance().getGameDir().resolve("negative");
            clean(work);
            Files.createDirectories(work);
            Material m = Material.make();
            Path id = work.resolve("bindfail-identity.json");
            Files.writeString(id, m.identityJson("https://127.0.0.1:1"), StandardCharsets.UTF_8);
            Object cfg = ModApi.config();
            ModApi.set(cfg, "serverEnabled", true);
            ModApi.set(cfg, "serverNetwork", "openziti");
            ModApi.set(cfg, "serviceName", "neg-bindfail");
            ModApi.set(cfg, "identityPath", id.toString());
        } catch (Exception | LinkageError t) {
            CompatChecks.record("neg-bindfail-setup", false, CompatChecks.rootCause(t));
            CompatChecks.writeResults();
            CompatChecks.haltSoon(1);
            return;
        }
        Thread t = new Thread(NegativeProbe::watchPort, "openziti-negative-watch");
        t.setDaemon(true);
        t.start();
    }

    private static volatile boolean startedAnyway;

    static void serverStarted() {
        startedAnyway = true;
    }

    private static int serverPort() throws IOException {
        Path props = FabricLoader.getInstance().getGameDir().resolve("server.properties");
        for (String line : Files.readAllLines(props)) {
            if (line.startsWith("server-port=")) return Integer.parseInt(line.substring("server-port=".length()).trim());
        }
        return 25565;
    }

    private static boolean portOpen(int port) {
        try (java.net.Socket s = new java.net.Socket()) {
            s.connect(new InetSocketAddress(InetAddress.getLoopbackAddress(), port), 250);
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    private static void watchPort() {
        try {
            int port = serverPort();
            Path log = FabricLoader.getInstance().getGameDir().resolve("logs/latest.log");
            long start = System.currentTimeMillis();
            long firstOpen = -1;
            long lastOpen = -1;
            long failedAt = -1;
            long closedSince = -1;
            while (System.currentTimeMillis() - start < 180_000) {
                long now = System.currentTimeMillis();
                if (portOpen(port)) {
                    if (firstOpen < 0) firstOpen = now - start;
                    lastOpen = now - start;
                    closedSince = -1;
                } else if (closedSince < 0) {
                    closedSince = now - start;
                }
                String text = Files.exists(log) ? Files.readString(log, StandardCharsets.UTF_8) : "";
                if (failedAt < 0 && (text.contains("Failed to bind Ziti listener") || text.contains("Failed to start the minecraft server"))) {
                    failedAt = now - start;
                }
                if (text.contains("Ziti listener bound on service")) {
                    CompatChecks.record("neg-bindfail-refused", false, "2.3 the bind succeeded against a dead controller");
                    break;
                }
                if (failedAt >= 0 && now - start > failedAt + 4000) break;
                Thread.sleep(100);
            }
            boolean failed = failedAt >= 0;
            boolean listeningNow = portOpen(port);
            CompatChecks.record("neg-bindfail-refused", failed && !startedAnyway, "2.3 overlay bind "
                + (failed ? "failed after " + failedAt / 1000 + "s" : "never failed in 180s (still waiting)")
                + (startedAnyway ? ", but the server started anyway" : ", the server did not start"));
            CompatChecks.record("neg-bindfail-port-closed", failed && !listeningNow, "2.3/8.1 the Minecraft port " + port
                + (listeningNow ? " is still open after the failed bind" : " is closed after the failed bind"));
            CompatChecks.record("neg-bindfail-never-open", firstOpen < 0, "8.1 plain TCP on port " + port
                + (firstOpen < 0 ? " was never open" : " was open from " + firstOpen / 1000.0 + "s to " + lastOpen / 1000.0
                    + "s after SERVER_STARTING while the overlay bind was pending"));
        } catch (Exception | LinkageError t) {
            CompatChecks.record("neg-bindfail-watch", false, CompatChecks.rootCause(t));
        } finally {
            CompatChecks.writeResults();
            CompatChecks.haltSoon(1);
        }
    }

    // ---- helpers ---------------------------------------------------------------------------------------------

    /** Starts from nothing: a run folder keeps what the last run left (fake environments pointing at dead ports). */
    private static void clean(Path dir) throws IOException {
        if (!Files.exists(dir)) return;
        try (var walk = Files.walk(dir)) {
            for (Path p : walk.sorted(java.util.Comparator.reverseOrder()).toList()) Files.delete(p);
        }
    }

    private static Class<?> cls(String name) throws ClassNotFoundException {
        return ModApi.cls(name);
    }

    /** The exception behind a reflective call. */
    private static Throwable unwrap(Throwable t) {
        while (t instanceof InvocationTargetException && t.getCause() != null) t = t.getCause();
        return t;
    }

    private static String chain(Throwable t) {
        StringBuilder b = new StringBuilder();
        for (Throwable c = t; c != null && b.length() < 600; c = c.getCause() == c ? null : c.getCause()) {
            if (b.length() > 0) b.append(" <- ");
            b.append(c.getClass().getSimpleName()).append(": ").append(c.getMessage());
        }
        return b.toString().replace('\n', ' ');
    }

    /** True when a message tells a person what went wrong: not blank, not a bare null or class name. */
    private static boolean readable(Throwable t) {
        for (Throwable c = t; c != null; c = c.getCause() == c ? null : c.getCause()) {
            String m = c.getMessage();
            if (m != null && m.trim().length() >= 12 && !m.startsWith("java.") && !m.equals("null")) return true;
        }
        return false;
    }

    private record Outcome(Object value, Throwable error, long ms, boolean timedOut) {}

    private static Outcome attempt(Callable<Object> c) {
        long start = System.nanoTime();
        Future<Object> f = pool.submit(c);
        try {
            Object v = f.get(BOUND_MS, TimeUnit.MILLISECONDS);
            return new Outcome(v, null, (System.nanoTime() - start) / 1_000_000, false);
        } catch (TimeoutException e) {
            f.cancel(true);
            return new Outcome(null, null, BOUND_MS, true);
        } catch (Exception e) {
            Throwable t = unwrap(e.getCause() != null ? e.getCause() : e);
            synchronized (seenMessages) {
                for (Throwable x = t; x != null; x = x.getCause() == x ? null : x.getCause()) {
                    if (x.getMessage() != null) seenMessages.add(x.getMessage());
                }
            }
            return new Outcome(null, t, (System.nanoTime() - start) / 1_000_000, false);
        }
    }

    /**
     * The scenario must fail (throw an Exception, not an Error), with a readable message, in bounded time. {@code
     * mustMention}, when given, must be in the message chain.
     */
    private static boolean expectFailure(String check, String row, Outcome o, String... mustMention) {
        if (o.timedOut) {
            CompatChecks.record(check, false, row + " hung: no answer after " + BOUND_MS / 1000 + "s");
            return false;
        }
        if (o.error == null) {
            CompatChecks.record(check, false, row + " was accepted, but it should be refused (returned " + o.value + ")");
            return false;
        }
        if (o.error instanceof Error) {
            CompatChecks.record(check, false, row + " threw an Error: " + chain(o.error));
            return false;
        }
        String c = chain(o.error);
        if (!readable(o.error)) {
            CompatChecks.record(check, false, row + " refused without a readable message: " + c);
            return false;
        }
        for (String m : mustMention) {
            if (!c.toLowerCase(Locale.ROOT).contains(m.toLowerCase(Locale.ROOT))) {
                CompatChecks.record(check, false, row + " message does not mention '" + m + "': " + c);
                return false;
            }
        }
        CompatChecks.record(check, true, row + " refused in " + o.ms + "ms: " + abbreviate(c));
        return true;
    }

    private static String abbreviate(String s) {
        return s.length() > 220 ? s.substring(0, 220) + "..." : s;
    }

    private static void write(Path p, byte[] b) throws IOException {
        Files.createDirectories(p.getParent());
        Files.write(p, b);
    }

    // ---- key material ----------------------------------------------------------------------------------------

    /** A self-signed EC key and certificate from keytool, as the PEM pieces an identity JSON holds, and as a store. */
    private static final class Material {
        Path p12;
        String keyPem;
        String certPem;
        KeyStore store;

        static Material make() throws Exception {
            Material m = new Material();
            m.p12 = work.resolve("fake.p12");
            Files.deleteIfExists(m.p12);
            String keytool = Path.of(System.getProperty("java.home"), "bin",
                System.getProperty("os.name").toLowerCase(Locale.ROOT).contains("win") ? "keytool.exe" : "keytool")
                .toString();
            Process p = new ProcessBuilder(keytool, "-genkeypair", "-alias", "fake", "-keyalg", "EC", "-keysize", "256",
                "-dname", "CN=localhost", "-ext", "san=ip:127.0.0.1,dns:localhost", "-validity", "2",
                "-storetype", "PKCS12", "-keystore", m.p12.toString(), "-storepass", "changeit")
                .redirectErrorStream(true).start();
            String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            if (!p.waitFor(60, TimeUnit.SECONDS) || p.exitValue() != 0) throw new IOException("keytool failed: " + out);
            m.store = KeyStore.getInstance("PKCS12");
            try (InputStream in = Files.newInputStream(m.p12)) {
                m.store.load(in, "changeit".toCharArray());
            }
            PrivateKey key = (PrivateKey) m.store.getKey("fake", "changeit".toCharArray());
            Certificate cert = m.store.getCertificate("fake");
            m.keyPem = pem("PRIVATE KEY", key.getEncoded());
            m.certPem = pem("CERTIFICATE", cert.getEncoded());
            return m;
        }

        String identityJson(String controller) {
            return "{\"ztAPI\":\"" + controller + "\",\"id\":{\"key\":\"pem:" + keyPem.replace("\n", "\\n")
                + "\",\"cert\":\"pem:" + certPem.replace("\n", "\\n") + "\",\"ca\":\"pem:"
                + certPem.replace("\n", "\\n") + "\"}}";
        }
    }

    private static String pem(String type, byte[] der) {
        String b64 = Base64.getMimeEncoder(64, new byte[] {'\n'}).encodeToString(der);
        return "-----BEGIN " + type + "-----\n" + b64 + "\n-----END " + type + "-----\n";
    }

    // ---- 1.x identity ----------------------------------------------------------------------------------------

    private static Outcome openContext(String identityPath) {
        return attempt(() -> {
            Object ctx = ModApi.call(ModApi.ZITI_MC, "openZitiContext", identityPath);
            return ctx;
        });
    }

    private static void identityScenarios(Material m) throws Exception {
        Path ids = work.resolve("ids");
        secrets.add(m.keyPem.split("\n")[1]);

        expectFailure("neg-identity-missing", "1.1", openContext(ids.resolve("nope.json").toString()), "nope.json");

        write(ids.resolve("empty.json"), new byte[0]);
        expectFailure("neg-identity-empty", "1.2", openContext(ids.resolve("empty.json").toString()), "enrolled OpenZiti identity");
        write(ids.resolve("not-enrolled.json"), "{\"hello\":\"world\"}".getBytes(StandardCharsets.UTF_8));
        expectFailure("neg-identity-not-enrolled", "1.2", openContext(ids.resolve("not-enrolled.json").toString()), "enrolled OpenZiti identity");
        write(ids.resolve("array.json"), "[1,2,3]".getBytes(StandardCharsets.UTF_8));
        expectFailure("neg-identity-json-array", "1.2", openContext(ids.resolve("array.json").toString()), "enrolled OpenZiti identity");

        write(ids.resolve("bare.pem"), (m.keyPem + m.certPem).getBytes(StandardCharsets.UTF_8));
        expectFailure("neg-identity-bare-pem", "1.3", openContext(ids.resolve("bare.pem").toString()), "enrolled OpenZiti identity");
        write(ids.resolve("garbage.json"), new byte[] {0, 1, 2, (byte) 0xff, (byte) 0xfe, 'x', 0, 9, 8, 7});
        expectFailure("neg-identity-garbage", "1.3", openContext(ids.resolve("garbage.json").toString()), "enrolled OpenZiti identity");
        Path p12 = ids.resolve("enrolled OpenZiti identity");
        write(p12, Files.readAllBytes(m.p12));
        expectFailure("neg-identity-p12", "1.3", openContext(p12.toString()), "enrolled OpenZiti identity");

        // A file:// reference where a path goes: it must be refused or resolved, never read as a relative path.
        Path real = ids.resolve("real.json");
        write(real, m.identityJson("https://127.0.0.1:1").getBytes(StandardCharsets.UTF_8));
        expectFailure("neg-identity-file-url", "1.5", openContext(real.toUri().toString()), "real.json");

        // UTF-16 with a byte order mark: valid JSON to a person, unreadable to a UTF-8 parser.
        Path u16 = ids.resolve("utf16.json");
        byte[] body = m.identityJson("https://127.0.0.1:1").getBytes(StandardCharsets.UTF_16LE);
        byte[] bom = new byte[body.length + 2];
        bom[0] = (byte) 0xff;
        bom[1] = (byte) 0xfe;
        System.arraycopy(body, 0, bom, 2, body.length);
        write(u16, bom);
        // The mod reads UTF-8, -16 and -32 (IdentityText.decode), so the file must be accepted. The controller is
        // dead, so what follows acceptance is the warm-up refusal; "not an enrolled identity" is the failure.
        Outcome u = openContext(u16.toString());
        if (u.timedOut) {
            CompatChecks.record("neg-identity-utf16", false, "1.4 hung");
        } else if (u.error == null) {
            CompatChecks.record("neg-identity-utf16", true, "1.4 loaded");
        } else if (chain(u.error).contains("enrolled OpenZiti identity")) {
            CompatChecks.record("neg-identity-utf16", false,
                "1.4 refused a UTF-16 identity the mod is meant to read: " + abbreviate(chain(u.error)));
        } else if (!(u.error instanceof Error) && readable(u.error) && chain(u.error).contains("OpenZiti controller")) {
            CompatChecks.record("neg-identity-utf16", true,
                "1.4 read the file; stopped at the dead controller: " + abbreviate(chain(u.error)));
        } else {
            CompatChecks.record("neg-identity-utf16", false, "1.4 failed for another reason: " + chain(u.error));
        }

        // 2.1: a well-formed identity whose controller is not there. A context that is not Active within the 15 s
        // warm-up is refused with a message naming the controller, in about that time, and is not cached (0.5.1 F1).
        Outcome down = openContext(real.toString());
        if (down.timedOut) {
            CompatChecks.record("neg-controller-down", false, "2.1 hung " + BOUND_MS / 1000 + "s on a dead controller");
        } else if (down.error instanceof Error) {
            CompatChecks.record("neg-controller-down", false, "2.1 threw an Error: " + chain(down.error));
        } else if (down.error == null) {
            CompatChecks.record("neg-controller-down", false,
                "2.1 returned a context although the controller is down (it must be refused, not cached)");
        } else if (!readable(down.error) || !chain(down.error).contains("OpenZiti controller")) {
            CompatChecks.record("neg-controller-down", false,
                "2.1 refused without naming the controller: " + chain(down.error));
        } else if (down.ms > WARMUP_BOUND_MS) {
            CompatChecks.record("neg-controller-down", false, "2.1 refused after " + down.ms + "ms; the warm-up is 15s");
        } else {
            Outcome cached = attempt(() -> ModApi.call(ModApi.ZITI_MC, "openZitiContextOrNull", real.toString()));
            CompatChecks.record("neg-controller-down", cached.error == null && cached.value == null,
                cached.error == null && cached.value == null
                    ? "2.1 refused: " + abbreviate(chain(down.error)) + " after " + down.ms + "ms, nothing cached"
                    : "2.1 refused, but the context was cached or unreadable: " + cached.value + " " + cached.error);
        }
    }

    // ---- 1.6 enrollment --------------------------------------------------------------------------------------

    private static String jwt(String issuer) {
        Base64.Encoder e = Base64.getUrlEncoder().withoutPadding();
        String header = e.encodeToString("{\"alg\":\"RS256\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.UTF_8));
        String payload = e.encodeToString(("{\"iss\":\"" + issuer + "\",\"sub\":\"neg\",\"jti\":\"neg\",\"em\":\"ott\","
            + "\"exp\":4102444800}").getBytes(StandardCharsets.UTF_8));
        return header + "." + payload + "." + e.encodeToString("not-a-signature".getBytes(StandardCharsets.UTF_8));
    }

    private static List<String> savedIdentities() throws IOException {
        Path dir = Path.of("config", "openziti");
        if (!Files.isDirectory(dir)) return List.of();
        try (var s = Files.list(dir)) {
            return s.map(p -> p.getFileName().toString()).sorted().toList();
        }
    }

    private static void enrollScenarios() throws Exception {
        List<String> before = savedIdentities();
        Path truncated = work.resolve("jwt/truncated.jwt");
        write(truncated, "eyJhbGciOiJSUzI1NiJ9.eyJpc3MiOiJo".getBytes(StandardCharsets.UTF_8));
        Path garbage = work.resolve("jwt/garbage.jwt");
        write(garbage, "this is not a token".getBytes(StandardCharsets.UTF_8));
        String dead = jwt("https://127.0.0.1:1");
        secrets.add(dead);
        Path unreachable = work.resolve("jwt/unreachable.jwt");
        write(unreachable, dead.getBytes(StandardCharsets.UTF_8));

        for (Path p : List.of(truncated, garbage, unreachable)) {
            String name = p.getFileName().toString().replace(".jwt", "");
            Outcome o = attempt(() -> ModApi.call("identity.IdentityFiles", "enroll", p));
            expectFailure("neg-enroll-" + name, "1.6", o, "Could not enroll");
        }
        List<String> after = savedIdentities();
        CompatChecks.record("neg-enroll-writes-nothing", after.equals(before),
            "1.6 config/openziti/ " + (after.equals(before) ? "unchanged" : "changed from " + before + " to " + after));
    }

    // ---- 3.x zrok2 against a fake API ------------------------------------------------------------------------

    /** A local https server that plays the zrok2 API. Behaviour is chosen per path prefix with {@link #reply}. */
    private static final class FakeZrok implements AutoCloseable {
        final HttpsServer server;
        final Map<String, int[]> status = new ConcurrentHashMap<>();
        final Map<String, String> body = new ConcurrentHashMap<>();
        final Map<String, AtomicInteger> calls = new ConcurrentHashMap<>();
        final List<String> requestBodies = new ArrayList<>();

        FakeZrok(Material m) throws Exception {
            KeyManagerFactory kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
            kmf.init(m.store, "changeit".toCharArray());
            TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            tmf.init(m.store);
            SSLContext server = SSLContext.getInstance("TLS");
            server.init(kmf.getKeyManagers(), tmf.getTrustManagers(), null);
            // The mod's HTTP client reads the default context when it is built, so the fake's certificate is
            // trusted for the rest of this (throwaway) JVM.
            SSLContext.setDefault(server);
            this.server = HttpsServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
            this.server.setHttpsConfigurator(new HttpsConfigurator(server));
            this.server.createContext("/", ex -> {
                String key = ex.getRequestMethod() + " " + ex.getRequestURI().getPath().replaceFirst("^/api/v2", "");
                CompatChecks.LOG.info("compat fake-zrok: {} from {}", key, ex.getRemoteAddress());
                calls.computeIfAbsent(key, k -> new AtomicInteger()).incrementAndGet();
                String req = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                synchronized (requestBodies) {
                    requestBodies.add(key + " " + req);
                }
                int[] code = status.getOrDefault(key, status.getOrDefault("*", new int[] {200}));
                String text = body.getOrDefault(key, body.getOrDefault("*", "{}"));
                byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
                ex.getResponseHeaders().add("Content-Type", "application/zrok.v1+json");
                // One request per connection: the client must not reuse one this server is about to close.
                ex.getResponseHeaders().add("Connection", "close");
                ex.sendResponseHeaders(code[0], bytes.length == 0 ? -1 : bytes.length);
                if (bytes.length > 0) ex.getResponseBody().write(bytes);
                ex.close();
            });
            this.server.setExecutor(Executors.newFixedThreadPool(4, r -> {
                Thread t = new Thread(r, "openziti-negative-fake-zrok");
                t.setDaemon(true);
                return t;
            }));
            this.server.start();
        }

        String url() {
            return "https://127.0.0.1:" + server.getAddress().getPort();
        }

        FakeZrok reply(String key, int code, String text) {
            status.put(key, new int[] {code});
            body.put(key, text);
            return this;
        }

        int count(String key) {
            AtomicInteger a = calls.get(key);
            return a == null ? 0 : a.get();
        }

        void reset() {
            status.clear();
            body.clear();
            calls.clear();
            synchronized (requestBodies) {
                requestBodies.clear();
            }
        }

        @Override
        public void close() {
            server.stop(0);
        }
    }

    private static Outcome openMode(Path root, String token, String endpoint, Path ledgerDir) {
        // open(root, token, api, ledgerDir) in 0.4.x; 0.5.0 adds the share token the config names (a trailing String).
        return attempt(() -> {
            for (java.lang.reflect.Method m : cls("zrok2.Zrok2Mode").getMethods()) {
                if (!m.getName().equals("open") || !java.lang.reflect.Modifier.isStatic(m.getModifiers())) continue;
                Class<?>[] t = m.getParameterTypes();
                if (t.length >= 4 && t[3] == Path.class) {
                    Object[] args = new Object[t.length];
                    args[0] = root.toString();
                    args[1] = token;
                    args[2] = endpoint;
                    args[3] = ledgerDir;
                    for (int i = 4; i < t.length; i++) args[i] = "";
                    return m.invoke(null, args);
                }
            }
            throw new NoSuchMethodException("Zrok2Mode.open(String, String, String, Path, ...)");
        });
    }

    private static boolean environmentExists(Path root) {
        // Empty directories and the lock file beside the root are fine; an environment is its two files.
        return Files.exists(root.resolve("environment.json")) || Files.exists(root.resolve("identities/environment.json"));
    }

    private static void zrokScenarios(Material m) throws Exception {
        // 3.7: an endpoint that is not https never gets a request, and so never gets the account token.
        for (String bad : new String[] {"http://127.0.0.1:1", "", "not a url", "ftp://example.org", "https://"}) {
            Outcome o = attempt(() -> cls("zrok2.Zrok2Client").getConstructor(String.class, String.class)
                .newInstance(bad, ACCOUNT_TOKEN));
            expectFailure("neg-zrok-endpoint-" + (bad.isEmpty() ? "blank" : bad.replaceAll("[^a-z]+", "-")), "3.7", o,
                "zrok2 API endpoint");
        }

        // 3.9: nothing listens at the API.
        Path rootDown = work.resolve("zrok-down/.zrok2");
        Outcome down = openMode(rootDown, ACCOUNT_TOKEN, "https://127.0.0.1:1", work.resolve("zrok-down/ledger"));
        if (expectFailure("neg-zrok-api-unreachable", "3.9", down)) {
            CompatChecks.record("neg-zrok-api-unreachable-clean", !environmentExists(rootDown),
                "3.9 no environment files left after the failed enable");
        }

        try (FakeZrok api = new FakeZrok(m)) {
            // 3.1: bad account token.
            api.reply("*", 401, "{\"message\":\"invalid token\"}");
            Path rootBad = work.resolve("zrok-badtoken/.zrok2");
            Outcome bad = openMode(rootBad, ACCOUNT_TOKEN, api.url(), work.resolve("zrok-badtoken/ledger"));
            if (expectFailure("neg-zrok-bad-token", "3.1", bad, "account token")) {
                boolean leaked = bad.error != null && chain(bad.error).contains(ACCOUNT_TOKEN);
                CompatChecks.record("neg-zrok-bad-token-clean", !environmentExists(rootBad) && !leaked,
                    "3.1 environment files left: " + environmentExists(rootBad) + ", token in message: " + leaked);
            }

            // 3.3: the environment limit, as the real controller answers it: 401 with no body on /enable, while the
            // account token itself still works (GET /overview answers).
            api.reset();
            api.reply("POST /enable", 401, "");
            api.reply("GET /overview", 200, "{\"environments\":[]}");
            Path rootLimit = work.resolve("zrok-limit/.zrok2");
            Outcome limit = openMode(rootLimit, ACCOUNT_TOKEN, api.url(), work.resolve("zrok-limit/ledger"));
            if (expectFailure("neg-zrok-limit", "3.3", limit, "environment limit")) {
                CompatChecks.record("neg-zrok-limit-clean", !environmentExists(rootLimit),
                    "3.3 no environment files left after a refused enable");
            }

            // 3.9: rate limited (the controller or a proxy in front of it).
            api.reset();
            api.reply("POST /enable", 429, "");
            expectFailure("neg-zrok-rate-limited", "3.9", openMode(work.resolve("zrok-rate/.zrok2"), ACCOUNT_TOKEN,
                api.url(), work.resolve("zrok-rate/ledger")), "rate limiting");

            // 3.9: a gateway page instead of JSON. The message stays short and keeps the status.
            api.reset();
            api.reply("POST /enable", 502, "<html><body>" + "Bad gateway ".repeat(200) + "</body></html>");
            Outcome html = openMode(work.resolve("zrok-html/.zrok2"), ACCOUNT_TOKEN, api.url(),
                work.resolve("zrok-html/ledger"));
            boolean htmlOk = expectFailure("neg-zrok-gateway-page", "3.9", html, "502");
            if (htmlOk) {
                int len = chain(html.error).length();
                CompatChecks.record("neg-zrok-gateway-page-short", len <= 700,
                    "3.9 the error is " + len + " characters long (a gateway page is not pasted whole)");
            }

            // 3.9: 200 with something that is not JSON.
            api.reset();
            api.reply("POST /enable", 200, "<html>captive portal</html>");
            expectFailure("neg-zrok-not-json", "3.9", openMode(work.resolve("zrok-nojson/.zrok2"), ACCOUNT_TOKEN,
                api.url(), work.resolve("zrok-nojson/ledger")));

            // 6.1 (zrok side): the enable works, then the environment cannot be saved.
            api.reset();
            api.reply("POST /enable", 200, "{\"identity\":\"neg-env-1\",\"cfg\":" + quote(m.identityJson("https://127.0.0.1:1")) + "}");
            Path rootBlocked = work.resolve("zrok-blocked/.zrok2");
            Files.createDirectories(rootBlocked);
            Files.writeString(rootBlocked.resolve("identities"), "a file where a directory has to go");
            Outcome blocked = openMode(rootBlocked, ACCOUNT_TOKEN, api.url(), work.resolve("zrok-blocked/ledger"));
            if (expectFailure("neg-zrok-save-fails", "6.1", blocked)) {
                CompatChecks.record("neg-zrok-save-fails-clean", !Files.exists(rootBlocked.resolve("environment.json")),
                    "6.1 no environment.json half written");
                // The account made an environment nobody holds; it counts against the limit until it is disabled.
                CompatChecks.record("neg-zrok-save-fails-disables", api.count("POST /enable") == 0 || api.count("POST /disable") >= 1,
                    "6.1 enable calls " + api.count("POST /enable") + ", disable calls " + api.count("POST /disable")
                        + " (an environment whose files could not be saved is not left in the account)");
            }

            // 3.5: /unaccess answers 404 (the share or access is already gone). On exit and on the next start.
            api.reset();
            api.reply("POST /enable", 200, "{\"identity\":\"neg-env-2\",\"cfg\":" + quote(m.identityJson("https://127.0.0.1:1")) + "}");
            api.reply("POST /access", 200, "{\"frontendToken\":\"neg-frontend\"}");
            api.reply("DELETE /unaccess", 404, "{\"message\":\"not found\"}");
            Path root404 = work.resolve("zrok-404/.zrok2");
            Path ledger404 = work.resolve("zrok-404/ledger");
            Outcome first = openMode(root404, ACCOUNT_TOKEN, api.url(), ledger404);
            if (first.error != null || first.value == null) {
                CompatChecks.record("neg-zrok-unaccess-404", false, "3.5 could not set up: " + chain(first.error));
            } else {
                Object mode = first.value;
                Outcome access = attempt(() -> ModApi.callOn(mode, "ensureAccess", "neg-share"));
                Outcome release = attempt(() -> {
                    ModApi.callOn(mode, "releaseAll");
                    return Boolean.TRUE;
                });
                boolean ok = access.error == null && release.error == null && !release.timedOut
                    && api.count("DELETE /unaccess") == 1;
                CompatChecks.record("neg-zrok-unaccess-404", ok, "3.5 exit with /unaccess 404: access "
                    + (access.error == null ? "made" : chain(access.error)) + ", release "
                    + (release.error == null ? "returned in " + release.ms + "ms" : chain(release.error))
                    + ", unaccess calls " + api.count("DELETE /unaccess"));
            }
        }

        accountTokenCleared(m);
    }

    // ---- 7.3 two games in one folder -------------------------------------------------------------------------

    /**
     * Another process holds the zrok2 ledger lock (a second game in the same folder). Opening the mode must still
     * work, without recording to disk, and must say so; creating a share must then be refused, not made unrecorded.
     */
    private static void twoInstances(Material m) throws Exception {
        Path dir = work.resolve("two/ledger");
        Files.createDirectories(dir);
        Path lock = dir.resolve("zrok2-ledger.lock");
        Path hold = work.resolve("Hold.java");
        Files.writeString(hold, "import java.nio.channels.*;import java.nio.file.*;"
            + "public class Hold{public static void main(String[] a)throws Exception{"
            + "FileChannel c=FileChannel.open(Path.of(a[0]),StandardOpenOption.CREATE,StandardOpenOption.WRITE);"
            + "FileLock l=c.lock();System.out.println(\"locked\");System.out.flush();Thread.sleep(40000);}}",
            StandardCharsets.UTF_8);
        String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        Process holder = new ProcessBuilder(java, hold.toString(), lock.toString()).redirectErrorStream(true).start();
        try (FakeZrok api = new FakeZrok(m)) {
            java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(holder.getInputStream()));
            String line = r.readLine();
            if (!"locked".equals(line)) {
                CompatChecks.record("neg-two-instances", false, "7.3 could not set up the lock holder: " + line);
                return;
            }
            api.reply("POST /enable", 200, "{\"identity\":\"neg-env-7\",\"cfg\":" + quote(m.identityJson("https://127.0.0.1:1")) + "}");
            Outcome o = openMode(work.resolve("two/.zrok2"), ACCOUNT_TOKEN, api.url(), dir);
            boolean recording = true;
            if (o.error == null && o.value != null) {
                try {
                    recording = (Boolean) ModApi.callOn(o.value, "ledgerRecording");
                } catch (ReflectiveOperationException e) {
                    CompatChecks.record("neg-two-instances-recording", false, "7.3 cannot read ledger state: " + e);
                }
            }
            CompatChecks.record("neg-two-instances-open", o.error == null && o.value != null && !recording,
                "7.3 open with the ledger held elsewhere: " + (o.error == null ? "opened, recording=" + recording
                    : chain(o.error)));
            if (o.error == null && o.value != null) {
                Object mode = o.value;
                Outcome rel = attempt(() -> {
                    ModApi.callOn(mode, "releaseAll");
                    return Boolean.TRUE;
                });
                CompatChecks.record("neg-two-instances-release", rel.error == null && !rel.timedOut,
                    "7.3 releaseAll while another game owns the ledger: " + (rel.error == null ? "ok" : chain(rel.error)));
            }
        } finally {
            holder.destroyForcibly();
        }
    }

    private static String quote(String s) {
        return new com.google.gson.JsonPrimitive(s).toString();
    }

    // ---- 5.2 token leaves the config -------------------------------------------------------------------------

    private static void accountTokenCleared(Material m) throws Exception {
        try (FakeZrok api = new FakeZrok(m)) {
            api.reply("POST /enable", 200, "{\"identity\":\"neg-env-3\",\"cfg\":" + quote(m.identityJson("https://127.0.0.1:1")) + "}");
            Object cfg = ModApi.config();
            Path root = work.resolve("zrok-token/.zrok2");
            ModApi.set(cfg, "zrok2Root", root.toString());
            ModApi.set(cfg, "zrok2AccountToken", ACCOUNT_TOKEN);
            ModApi.set(cfg, "zrok2ApiEndpoint", api.url());
            ModApi.call("ZitiMc", "saveConfig");
            Outcome o = attempt(() -> ModApi.call("ZitiMc", "zrok2"));
            if (o.error != null) {
                CompatChecks.record("neg-account-token-cleared", false, "5.2 enable through ZitiMc.zrok2() failed: "
                    + chain(o.error));
                return;
            }
            String field = (String) ModApi.get(cfg, "zrok2AccountToken");
            Path file = FabricLoader.getInstance().getConfigDir().resolve("openziti.json");
            String disk = Files.exists(file) ? Files.readString(file, StandardCharsets.UTF_8) : "";
            boolean ok = field.isBlank() && !disk.contains(ACCOUNT_TOKEN);
            CompatChecks.record("neg-account-token-cleared", ok, "5.2 token in memory config: " + !field.isBlank()
                + ", in " + file.getFileName() + " on disk: " + disk.contains(ACCOUNT_TOKEN));
            // The environment keeps the token, and that file must not be readable by others (POSIX only).
            Path env = root.resolve("environment.json");
            if (!Files.exists(env)) {
                CompatChecks.record("neg-environment-saved", false, "5.2 no environment.json at " + env);
            } else if (Files.getFileStore(env).supportsFileAttributeView("posix")) {
                var perms = Files.getPosixFilePermissions(env);
                boolean owner = perms.stream().allMatch(p -> p.name().startsWith("OWNER"));
                CompatChecks.record("neg-environment-owner-only", owner, "6.3 environment.json permissions " + perms);
            } else {
                CompatChecks.skip("neg-environment-owner-only", "6.3 not a POSIX file system");
            }
            // Put the config back for what follows.
            ModApi.set(cfg, "zrok2Root", "");
            ModApi.set(cfg, "zrok2ApiEndpoint", "");
            ModApi.call("ZitiMc", "saveConfig");
        }
    }

    // ---- 7.1 config on disk ----------------------------------------------------------------------------------

    private static void configScenarios() throws Exception {
        Path file = FabricLoader.getInstance().getConfigDir().resolve("openziti.json");
        byte[] original = Files.exists(file) ? Files.readAllBytes(file) : null;
        Class<?> autoConfig = Class.forName("me.shedaniel.autoconfig.AutoConfig");
        Class<?> configClass = cls("config.ZitiMcConfig");
        Object holder = autoConfig.getMethod("getConfigHolder", Class.class).invoke(null, configClass);
        String[][] variants = {
            {"empty", ""},
            {"truncated", "{\"identityPath\":\"config/openz"},
            {"array", "[]"},
            {"binary", "\u0000\u0001\u0002ÿþ"},
            {"wrong-types", "{\"serverEnabled\":\"yes\",\"identityPath\":42}"},
            {"unknown-keys", "{\"serviceName\":\"kept-name\",\"someFutureKey\":{\"a\":1}}"},
            {"utf8-bom", "﻿{\"serviceName\":\"bom-name\"}"},
        };
        for (String[] v : variants) {
            Files.writeString(file, v[1], StandardCharsets.UTF_8);
            Outcome o = attempt(() -> holder.getClass().getMethod("load").invoke(holder));
            Object cfg = ModApi.config();
            String name = "neg-config-" + v[0];
            if (o.error != null) {
                CompatChecks.record(name, false, "7.1 loading a " + v[0] + " openziti.json throws: " + chain(o.error));
            } else if (cfg == null) {
                CompatChecks.record(name, false, "7.1 loading a " + v[0] + " openziti.json leaves no config object");
            } else {
                boolean serverOn = (boolean) ModApi.get(cfg, "serverEnabled");
                String service = (String) ModApi.get(cfg, "serviceName");
                String identity = (String) ModApi.get(cfg, "identityPath");
                boolean keepsKnown = !v[0].equals("unknown-keys") || "kept-name".equals(service);
                boolean ok = !serverOn && identity != null && service != null && keepsKnown;
                CompatChecks.record(name, ok, "7.1 " + v[0] + ": loaded, serverEnabled=" + serverOn + ", serviceName="
                    + service);
            }
        }
        // Back to what the run started with.
        if (original != null) Files.write(file, original);
        else Files.deleteIfExists(file);
        holder.getClass().getMethod("load").invoke(holder);
    }

    // ---- 5.1 secrets in logs ---------------------------------------------------------------------------------

    private static void secretsInLogs(Material m) throws Exception {
        Thread.sleep(1500);
        List<Path> logs = new ArrayList<>();
        Path dir = FabricLoader.getInstance().getGameDir().resolve("logs");
        for (String n : new String[] {"latest.log", "openziti-mc.log"}) {
            if (Files.isRegularFile(dir.resolve(n))) logs.add(dir.resolve(n));
        }
        List<String> hits = new ArrayList<>();
        for (Path p : logs) {
            String text = Files.readString(p, StandardCharsets.UTF_8);
            for (String s : secrets) {
                if (!s.isBlank() && text.contains(s)) hits.add(p.getFileName() + " has " + abbreviate(s).substring(0, Math.min(12, s.length())) + "...");
            }
            if (text.contains("BEGIN PRIVATE KEY") || text.contains("BEGIN EC PRIVATE KEY")) {
                hits.add(p.getFileName() + " has a PEM private key");
            }
        }
        synchronized (seenMessages) {
            for (String msg : seenMessages) {
                for (String s : secrets) if (!s.isBlank() && msg.contains(s)) hits.add("an error message has a secret");
            }
        }
        CompatChecks.record("neg-secrets-not-in-logs", hits.isEmpty() && !logs.isEmpty(), "5.1 scanned " + logs.size()
            + " log(s) and " + seenMessages.size() + " error messages for the account token, the key, the token jwt: "
            + (hits.isEmpty() ? "none found" : String.join("; ", hits)));
    }
}
