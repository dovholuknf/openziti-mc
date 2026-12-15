package org.openziti.minecraft.zrok2;

import com.google.gson.JsonObject;
import org.openziti.minecraft.ZitiMc;
import org.openziti.minecraft.identity.PrivateFiles;

import java.io.IOException;
import java.net.InetAddress;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * zrok2 mode. The zrok2 REST API is the control plane only: it enables the environment and
 * creates the accesses and shares that grant this environment's OpenZiti identity Dial or
 * Bind on a share's service. All Minecraft traffic then flows through the OpenZiti SDK,
 * exactly as it does without zrok2.
 *
 * <p>Client side: a server address that is a zrok2 share token gets a private access
 * ({@code POST /access}) before the first dial. Accesses last until the game exits.
 *
 * <p>Host side: the mod hosts a reserved private tcpTunnel share. It creates the share on
 * first use ({@code POST /share}) and reuses it after that, so its token, which is the
 * OpenZiti service the mod binds, never changes.
 *
 * <p>Each game records its accesses in {@link Zrok2Ledger}, and after a crash removes only
 * those. Several games can share one zrok2 environment.
 */
public final class Zrok2Mode {

    /** Written into the access bind address and the share target, so people can tell them apart. */
    public static final String MARKER = "openziti-mc";

    /** Do not retry a failed access for this long, so the server-list pinger does not hammer the API. */
    private static final long ACCESS_RETRY_NANOS = TimeUnit.SECONDS.toNanos(30);

    /** Game exit waits at most this long for zrok2 to remove this game's accesses. */
    private static final Duration RELEASE_TIMEOUT = Duration.ofSeconds(5);

    private final Zrok2Environment env;
    private final Zrok2Client client;
    private final Zrok2Ledger ledger;
    private final Map<String, String> accesses = new ConcurrentHashMap<>();
    private final Map<String, AccessFailure> accessFailures = new ConcurrentHashMap<>();
    private final Map<String, Long> accessMadeAt = new ConcurrentHashMap<>();

    private record AccessFailure(long at, int status, String message, long waitNanos, boolean explained) {}

    private volatile boolean lastReserveRemade;

    /** Id of this run; part of the access bind address so a crashed run's accesses can be found. */
    private String runId = "";
    /** One line saying what start-up cleanup removed, or null. */
    private volatile String cleanupNotice;

    private Zrok2Mode(Zrok2Environment env, Zrok2Ledger ledger) throws IOException {
        this.env = env;
        this.client = new Zrok2Client(env.apiEndpoint(), env.accountToken());
        this.ledger = ledger;
    }

    /**
     * Loads the zrok2 environment at {@code configuredRoot} (blank = {@code ~/.zrok2}). When
     * none exists and an account token is configured, enables a new environment and saves it
     * in the CLI's layout. Then removes what this game left behind after a crash.
     *
     * @param keepShareToken the share the config names, which is never a leftover; may be blank
     */
    public static Zrok2Mode open(String configuredRoot, String accountToken, String apiEndpoint,
                                 Path ledgerDir, String keepShareToken) throws IOException {
        Path root = Zrok2Environment.resolveRoot(configuredRoot);
        if (!Zrok2Environment.exists(root)) {
            if (accountToken == null || accountToken.isBlank()) {
                // Shown on the disconnect screen: no path, which wraps over several lines there.
                throw new IOException("zrok is not set up on this computer. Enter your zrok enable token"
                    + " on Add Server or Open to LAN, or run `zrok2 enable`.");
            }
            enableLocked(root, accountToken, apiEndpoint);
        }
        Zrok2Environment env = Zrok2Environment.load(root);
        ZitiMc.LOG.info("zrok2 mode: environment {} at {} (api {})", env.envZId(), root, env.apiEndpoint());
        Zrok2Mode mode = new Zrok2Mode(env, Zrok2Ledger.open(ledgerDir));
        mode.removeLeftovers(keepShareToken);
        return mode;
    }

    /**
     * Enables an environment while holding a lock beside the root, and checks again under it:
     * two games starting together on one computer would otherwise each enable one, and the
     * first would be left behind in the account with nothing on disk to remove it.
     */
    private static void enableLocked(Path root, String accountToken, String apiEndpoint) throws IOException {
        Path abs = root.toAbsolutePath();
        Files.createDirectories(abs.getParent());
        Path lockFile = abs.resolveSibling(abs.getFileName() + ".openziti-mc.lock");
        try (FileChannel ch = FileChannel.open(lockFile, StandardOpenOption.CREATE, StandardOpenOption.WRITE);
             FileLock ignored = ch.lock()) {
            if (Zrok2Environment.exists(root)) return;
            // An environment.json without its identity is unusable. Moved aside before the new identity is
            // written, so no other game sees that identity paired with the old file, which exists() would take
            // for an environment and so skip this lock; the new environment.json is written last.
            Zrok2Environment.setAsideStale(root);
            // Each /enable makes an environment in the account: check the secrets can be saved first.
            PrivateFiles.checkCanWrite(Zrok2Environment.identityFile(root).getParent());
            PrivateFiles.checkCanWrite(abs);
            Zrok2Client enabler = new Zrok2Client(apiEndpoint, accountToken);
            JsonObject resp;
            try {
                resp = enabler.enable(MARKER, hostName());
            } catch (Zrok2Client.Zrok2Exception e) {
                throw friendly(Zrok2Limits.Op.ENABLE, e, enabler, null, null);
            }
            String zid = Zrok2Environment.string(resp, "identity");
            String cfg = Zrok2Environment.string(resp, "cfg");
            if (zid.isEmpty() || cfg.isEmpty()) {
                throw new IOException("zrok2 /enable answered without an identity; nothing was saved");
            }
            ZitiMc.LOG.info("Enabling zrok2 environment {} at {} against {}", zid, root, apiEndpoint);
            try {
                Zrok2Environment.save(root, accountToken, zid, apiEndpoint, cfg);
            } catch (IOException | RuntimeException e) {
                // Nothing usable is on disk, so a retry would enable another: remove this one.
                try {
                    enabler.disable(zid);
                    ZitiMc.LOG.warn("Saving zrok2 environment {} failed; disabled it again", zid);
                } catch (IOException d) {
                    ZitiMc.LOG.error("Saving zrok2 environment {} failed, and disabling it failed too ({});"
                        + " remove it on the zrok2 web console", zid, d.getMessage());
                }
                throw e;
            }
            ZitiMc.LOG.info("Enabled zrok2 environment {} at {}", zid, root);
        }
    }

    public Zrok2Environment environment() {
        return env;
    }

    /** True when this game made an access to {@code shareToken} that it still holds. */
    public boolean hasAccess(String shareToken) {
        return accesses.containsKey(shareToken);
    }

    /**
     * Makes sure this game holds an access to {@code shareToken}. Returns true when a new
     * access was created, which means the dial policy is new and the SDK's cached service
     * list does not have the service yet.
     */
    public synchronized boolean ensureAccess(String shareToken) throws IOException {
        if (accesses.containsKey(shareToken)) return false;
        AccessFailure failed = accessFailures.get(shareToken);
        if (failed != null && System.nanoTime() - failed.at() < failed.waitNanos()) {
            // Repeat the real error: one dial can reach this twice (connectToServer, then connect).
            if (failed.status() > 0) {
                Zrok2Client.Zrok2Exception again = new Zrok2Client.Zrok2Exception(failed.status(), failed.message());
                throw failed.explained() ? again.explain() : again;
            }
            throw new IOException(failed.message());
        }
        // Claimed before the lookup: taking the ledger over from a game that has exited archives the accesses it
        // recorded, so none of them is looked up here and then written over by the new access.
        ledger.requireRecording();
        // An earlier access to this share that is still recorded: remove it first, and if that fails
        // keep its record in the unresolved list so the new access does not overwrite it.
        String leftover = ledger.access(shareToken);
        if (leftover != null) {
            try {
                client.unaccess(env.envZId(), shareToken, leftover);
                ledger.removeAccess(shareToken, leftover);
            } catch (IOException e) {
                // Also on a 404, which zrok2 returns when the delete failed too: start-up checks the overview.
                ledger.orphanAccess(env.apiEndpoint(), shareToken, leftover);
                ZitiMc.LOG.warn("Earlier zrok2 access {} to '{}' not removed; kept for the next start: {}",
                    leftover, shareToken, e.getMessage());
            }
        }
        ledger.requireRecording();
        // A POST in flight when the game dies must be found by the next start, not retired as settled.
        ledger.touchRun(runId);
        try {
            String frontendToken = client.access(env.envZId(), shareToken, bindAddress());
            accesses.put(shareToken, frontendToken);
            accessMadeAt.put(shareToken, System.nanoTime());
            ledger.addAccess(env.apiEndpoint(), shareToken, frontendToken);
            accessFailures.remove(shareToken);
            ZitiMc.LOG.info("zrok2 access to share '{}' created (frontend {})", shareToken, frontendToken);
            return true;
        } catch (IOException e) {
            int status = e instanceof Zrok2Client.Zrok2Exception z ? z.status() : 0;
            long wait = ACCESS_RETRY_NANOS;
            if (e instanceof Zrok2Client.Zrok2Exception ze) {
                e = friendly(Zrok2Limits.Op.ACCESS, ze, client, env.envZId(), shareToken);
                if (ze.retryAfter() >= 0) wait = TimeUnit.SECONDS.toNanos(ze.retryAfter());
            }
            accessFailures.put(shareToken, new AccessFailure(System.nanoTime(), status, e.getMessage(), wait,
                e instanceof Zrok2Client.Zrok2Exception x && x.explained()));
            throw e;
        }
    }

    /** The bind address of this run's accesses: the marker, then the run id. */
    private String bindAddress() {
        return MARKER + ":" + runId;
    }

    /**
     * Replaces a limit answer with a message that says which limit and what to do. Asks the
     * API (GET /overview) what it needs to tell a limit from a wrong token, a deleted
     * environment or a missing share. Anything that is not recognisably a limit comes back
     * unchanged.
     *
     * @param envZId     the environment the failed request used, or null
     * @param shareToken the share an access was for, or null
     */
    private static Zrok2Client.Zrok2Exception friendly(Zrok2Limits.Op op, Zrok2Client.Zrok2Exception e,
                                                       Zrok2Client client, String envZId, String shareToken) {
        Boolean tokenWorks = null;
        Boolean envExists = null;
        Boolean shareExists = null;
        boolean shareLimited = false;
        if (e.status() == 401 || (op == Zrok2Limits.Op.ACCESS && e.status() == 404 && shareToken != null)) {
            try {
                JsonObject ov = client.overview();
                tokenWorks = true;
                boolean sawEnv = false;
                boolean sawShare = false;
                boolean limited = false;
                if (ov.has("environments") && ov.get("environments").isJsonArray()) {
                    for (var envEl : ov.getAsJsonArray("environments")) {
                        JsonObject er = envEl.getAsJsonObject();
                        JsonObject environment = er.has("environment") && er.get("environment").isJsonObject()
                            ? er.getAsJsonObject("environment") : new JsonObject();
                        if (envZId != null && envZId.equals(Zrok2Environment.string(environment, "zId"))) sawEnv = true;
                        if (shareToken != null && er.has("shares") && er.get("shares").isJsonArray()) {
                            for (var shEl : er.getAsJsonArray("shares")) {
                                JsonObject sh = shEl.getAsJsonObject();
                                if (shareToken.equals(Zrok2Environment.string(sh, "shareToken"))) {
                                    sawShare = true;
                                    limited = sh.has("limited") && sh.get("limited").getAsBoolean();
                                }
                            }
                        }
                    }
                }
                if (envZId != null) envExists = sawEnv;
                if (shareToken != null) {
                    shareExists = sawShare;
                    shareLimited = limited;
                }
            } catch (Zrok2Client.Zrok2Exception probe) {
                if (probe.status() == 401) tokenWorks = Boolean.FALSE;
            } catch (IOException | RuntimeException probe) {
                ZitiMc.LOG.info("Could not tell which zrok2 limit applies: {}", probe.getMessage());
            }
        }
        if (e.status() == 401 && Boolean.FALSE.equals(tokenWorks)) {
            return new Zrok2Client.Zrok2Exception(401, "zrok rejected your account token. Copy it again from"
                + " your account page at zrok.io, or enter a new one.", -1).explain();
        }
        String msg = Zrok2Limits.explain(op, e, tokenWorks, envExists, shareExists, shareLimited);
        if (msg == null) return e;
        ZitiMc.LOG.info("zrok2 limit: {} ({})", msg, e.getMessage());
        return new Zrok2Client.Zrok2Exception(e.status(), msg, e.retryAfter()).explain();
    }

    /** Why the last access to {@code shareToken} failed, while that failure still holds; else null. */
    public String accessFailureMessage(String shareToken) {
        AccessFailure f = accessFailures.get(shareToken);
        // Outlives the retry wait: a fallback dial can take 30 s to fail, and the reason should still be there.
        if (f == null || System.nanoTime() - f.at() >= Math.max(f.waitNanos(), TimeUnit.MINUTES.toNanos(5))) return null;
        return f.message();
    }

    /**
     * Returns the reserved share to host, like {@code zrok2 create share}: the share is created
     * on first use and then reused on every later start. The mod deletes it only to switch it
     * between open and closed (see below); otherwise remove it with
     * {@code zrok2 delete share <token>} or the zrok2 web console.
     *
     * <p>On an existing share, the access grants are brought in line with {@code accessGrants}.
     * The zrok2 API cannot change the permission mode of a share. When {@code open} does not
     * match the share, the share is deleted and made again with the same token if
     * {@code remake} is true. That drops every friend's access, so they must join again.
     * Otherwise hosting fails and says how to fix it.
     */
    public String reserveShare(String token, boolean open, List<String> accessGrants, boolean remake)
            throws IOException {
        return reserveShare(token, open, accessGrants, remake, () -> true);
    }

    /**
     * {@link #reserveShare(String, boolean, List, boolean)} for a start that can be given up while it
     * runs: {@code wanted} is asked right before the share is made, deleted for a remake, and before its
     * grants change, and when it answers false nothing more is done to the share.
     */
    public String reserveShare(String token, boolean open, List<String> accessGrants, boolean remake,
                               java.util.function.BooleanSupplier wanted) throws IOException {
        lastReserveRemade = false;
        // Claimed before the share is read, and held from then on: a claim made after the read could follow another
        // game's remake of this share, and the decision below would rest on what the share was before it.
        boolean ledgerHeld = (!open || remake) && ledger.claim();
        JsonObject detail = client.shareDetail(token);
        if (detail != null) {
            String owner = Zrok2Environment.string(detail, "envZId");
            String shareMode = Zrok2Environment.string(detail, "shareMode");
            String backendMode = Zrok2Environment.string(detail, "backendMode");
            if (!env.envZId().equals(owner)) {
                throw new IOException("zrok2 share '" + token + "' belongs to another environment ("
                    + owner + ") of your account; only that environment can host it");
            }
            if (!"private".equals(shareMode) || !"tcpTunnel".equals(backendMode)) {
                throw new IOException("zrok2 share '" + token + "' is " + shareMode + "/" + backendMode
                    + "; hosting needs a private tcpTunnel share");
            }
            boolean shareOpen = client.isShareOpen(env.envZId(), token);
            if (!open || (shareOpen != open && remake)) requireLedger(ledgerHeld);
            if (shareOpen != open && !remake) {
                throw new IOException("zrok2 share '" + token + "' is " + (shareOpen ? "open" : "closed")
                    + " but the setting says " + (open ? "open" : "closed") + ". zrok2 cannot change this on"
                    + " an existing share: change the setting back, or set 'zrok2RemakeShare' to true in"
                    + " config/openziti.json so the mod deletes and remakes it (friends must join again)");
            }
            if (shareOpen != open) {
                // Deleting drops every friend's access, so refuse what zrok2 would refuse before that.
                if (!open) checkEmails(accessGrants);
                // Only a row keyed by this environment says the mod made this share: a bare-token row may be another's.
                if (!shareOpen && ledger.grants(grantKey(token)) == null) {
                    // If the remake failed, the share could only be made again with nobody allowed.
                    throw new IOException("zrok2 share '" + token + "' was made outside this game, so the mod"
                        + " does not know who may join it and cannot put them back if remaking it fails."
                        + " Delete it with `zrok2 delete share " + token + "` and host again");
                }
                // Fail closed: the replacement's pending record and grant intent are written first, so a ledger
                // that cannot take them stops here, before anything is deleted.
                String key = grantKey(token);
                List<String> grantsBefore = ledger.grants(key);
                // What to put back if the remake fails, a pre-release's bare-token grants included.
                List<String> restoreTo = grantsBefore == null ? List.of() : normalize(grantsBefore);
                // zrok2 refuses to create a share while the account is over its data limit, but still deletes one:
                // a remake then would leave no share at all.
                requireNotLimited(token);
                List<String> maybeBefore = ledger.maybeGrants(key);
                // The old share's journal stays until the delete is confirmed: the replacement's grants are added
                // to it, not written over it.
                List<String> keep = new ArrayList<>(maybeBefore);
                if (!open) normalize(accessGrants).stream().filter(x -> !keep.contains(x)).forEach(keep::add);
                if (!wanted.getAsBoolean()) throw new ZitiMc.SupersededException();
                String marker = journalCreate(token, open, accessGrants, keep);
                // Once more after the journal write, the last moment before the delete: given up now, the intent is
                // undone as for a refused delete. Given up while /unshare is out, the old share is put back below.
                if (!wanted.getAsBoolean()) {
                    ledger.removePendingCreate(env.envZId(), token, marker);
                    ledger.restoreGrantState(key, grantsBefore, maybeBefore);
                    throw new ZitiMc.SupersededException();
                }
                try {
                    client.unshare(env.envZId(), token);
                } catch (Zrok2Client.Zrok2Exception e) {
                    if (definitelyRefused(e.status())) {
                        ledger.removePendingCreate(env.envZId(), token, marker);
                        ledger.restoreGrantState(key, grantsBefore, maybeBefore);
                    }
                    throw e;
                }
                lastReserveRemade = true;
                ZitiMc.LOG.info("Deleted zrok2 share '{}' to remake it {}", token, open ? "open" : "closed");
                // Given up while the delete was answered: the share is made again as it was (mode and the grants this
                // game recorded), never in the mode the abandoned request asked for.
                if (!wanted.getAsBoolean()) {
                    ledger.removePendingCreate(env.envZId(), token, marker);
                    ledger.restoreGrantState(key, grantsBefore, maybeBefore);
                    ZitiMc.SupersededException superseded = new ZitiMc.SupersededException();
                    restore(token, shareOpen, restoreTo, superseded);
                    throw superseded;
                }
                try {
                    return postCreate(token, open, accessGrants, marker);
                } catch (IOException e) {
                    restore(token, shareOpen, restoreTo, e);
                    throw e;
                }
            }
            if (!open) syncGrants(token, accessGrants, wanted);
            ZitiMc.LOG.info("Using reserved zrok2 share '{}'", token);
            return token;
        }
        if (!open) requireLedger(ledgerHeld);
        return createNamed(token, open, accessGrants, wanted);
    }

    /**
     * The grants of a closed share are reconciled from the ledger, so a game that does not own it (another game in
     * this folder does) would see an empty list and leave removed friends allowed. Claims it, or refuses to host.
     */
    private void requireLedger(boolean held) throws IOException {
        if (held) return;
        throw new IOException("another game started from this folder holds zrok2-ledger.json, the record of which"
            + " friends this game allowed on its share, so the friend list cannot be brought up to date here. Close"
            + " that game, then host again");
    }

    /**
     * True when the last {@link #reserveShare} deleted the share, even if it then failed: the
     * token now names a new OpenZiti service, or none.
     */
    public boolean lastReserveRemade() {
        return lastReserveRemade;
    }

    /**
     * Makes the share again as it was after a remake failed, so the token keeps working. The
     * friends' accesses are gone either way; they make new ones when they join. A closed share
     * gets back only the grants this game set: grants made with the CLI or web console are lost.
     */
    private void restore(String token, boolean open, List<String> grants, IOException why) {
        try {
            create(token, open, grants == null ? List.of() : grants, () -> true);
            if (open) {
                ZitiMc.LOG.warn("Remaking zrok2 share '{}' failed ({}); made it again open, as before",
                    token, why.getMessage());
            } else {
                ZitiMc.LOG.warn("Remaking zrok2 share '{}' failed ({}); made it again closed with the {} friend(s)"
                    + " this game had allowed. Friends allowed with the zrok2 CLI or web console must be added again",
                    token, why.getMessage(), grants == null ? 0 : grants.size());
            }
        } catch (IOException e) {
            ZitiMc.LOG.error("Remaking zrok2 share '{}' failed ({}), and making it again as before failed too ({});"
                + " host again to retry", token, why.getMessage(), e.getMessage());
        }
    }

    /** A zrok2 account is named by its email; anything else makes zrok2 refuse the whole list. */
    private static void checkEmails(List<String> accessGrants) throws IOException {
        for (String e : normalize(accessGrants)) {
            if (!EMAIL.matcher(e).matches()) {
                throw new IOException("'" + e + "' is not an email address; every friend must be the email of"
                    + " a zrok2 account");
            }
        }
    }

    private static final java.util.regex.Pattern EMAIL = java.util.regex.Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");

    private String createNamed(String token, boolean open, List<String> accessGrants,
                               java.util.function.BooleanSupplier wanted) throws IOException {
        try {
            return create(token, open, accessGrants, wanted);
        } catch (Zrok2Client.Zrok2Exception e) {
            if (e.status() == 409) {
                throw new IOException("zrok2 share token '" + token + "' is taken or not allowed;"
                    + " pick another name (up to " + Zrok2Tokens.MAX_NAME + " lowercase letters, digits, dashes)", e);
            }
            throw e;
        }
    }

    /**
     * Creates a reserved share with a random name, trying a new name if zrok2 says one is
     * taken. Returns the full token; the caller must save its name so later starts reuse the
     * same share.
     */
    public String reserveRandomShare(boolean open, List<String> accessGrants) throws IOException {
        return reserveRandomShare(open, accessGrants, () -> true);
    }

    /** {@link #reserveRandomShare(boolean, List)}, stopping before any create once {@code wanted} answers false. */
    public String reserveRandomShare(boolean open, List<String> accessGrants,
                                     java.util.function.BooleanSupplier wanted) throws IOException {
        lastReserveRemade = false;
        if (!open) requireLedger(ledger.claim());
        Zrok2Client.Zrok2Exception last = null;
        for (int attempt = 0; attempt < 3; attempt++) {
            try {
                String token = Zrok2Tokens.token(Zrok2Tokens.randomName());
                return create(token, open, accessGrants, wanted);
            } catch (Zrok2Client.Zrok2Exception e) {
                if (e.status() != 409) throw e;
                last = e;
            }
        }
        throw last;
    }

    /** The caller saved {@code shareToken} to the config, so it is no longer a leftover if the game crashes. */
    public void confirmShare(String shareToken) {
        ledger.removePendingShare(env.envZId(), shareToken);
    }

    private static boolean definitelyRefused(int status) {
        return status >= 400 && status < 500 && status != 408;
    }

    /** One line about what start-up cleanup removed, or null when it removed nothing. */
    public String cleanupNotice() {
        return cleanupNotice;
    }

    /** True when this game created or updated {@code shareToken}, so it exists in zrok2 as far as the mod knows. */
    public boolean madeShare(String shareToken) {
        return ledger.grants(grantKey(shareToken)) != null;
    }

    /**
     * Forgets this game's access to {@code shareToken} so the next {@link #ensureAccess} makes
     * a new one. The caller found that the access no longer lets the game dial, for example
     * because the host remade the share. An access younger than {@link #ACCESS_RETRY_NANOS}
     * is kept: the SDK may not list its service yet. The old access is removed if zrok2 still
     * has it.
     */
    public synchronized void forgetStaleAccess(String shareToken) {
        Long madeAt = accessMadeAt.get(shareToken);
        if (madeAt == null || System.nanoTime() - madeAt < ACCESS_RETRY_NANOS) return;
        String frontendToken = accesses.remove(shareToken);
        accessMadeAt.remove(shareToken);
        if (frontendToken == null) return;
        ZitiMc.LOG.info("zrok2 access to '{}' no longer lets this game dial; making a new one", shareToken);
        // The ledger keeps the old access until zrok2 says it is gone, so a later start can still remove it.
        try {
            client.unaccess(env.envZId(), shareToken, frontendToken);
            ledger.removeAccess(shareToken, frontendToken);
        } catch (IOException e) {
            ledger.orphanAccess(env.apiEndpoint(), shareToken, frontendToken);
            ZitiMc.LOG.info("Old zrok2 access {} to '{}' not removed: {}", frontendToken, shareToken, e.getMessage());
        }
    }

    /** True when zrok2 answered that the access does not exist, so there is nothing left to remove. */
    private static boolean gone(IOException e) {
        return e instanceof Zrok2Client.Zrok2Exception z && z.status() == 404;
    }

    /**
     * Journals and creates a share. {@code wanted} is asked after the journal write, the last moment before the POST:
     * given up then, this create's record and grant intent are taken back and nothing is sent.
     */
    private String create(String token, boolean open, List<String> accessGrants,
                          java.util.function.BooleanSupplier wanted) throws IOException {
        String key = grantKey(token);
        List<String> maybeBefore = ledger.maybeGrants(key);
        String marker = journalCreate(token, open, accessGrants, open ? List.of() : normalize(accessGrants));
        if (!wanted.getAsBoolean()) {
            ledger.removePendingCreate(env.envZId(), token, marker);
            ledger.restoreGrantState(key, ledger.grants(key), maybeBefore);
            throw new ZitiMc.SupersededException();
        }
        return postCreate(token, open, accessGrants, marker);
    }

    /** Throws, before anything is deleted, when the account is over its data limit (GET /overview accountLimited). */
    private void requireNotLimited(String token) throws IOException {
        JsonObject ov;
        try {
            ov = client.overview();
        } catch (IOException | RuntimeException e) {
            throw new IOException("zrok2 share '" + token + "' needs to be remade, but the mod could not check that"
                + " your account is under its data limit first (" + e.getMessage() + "); try again in a moment", e);
        }
        // The overview cannot say whether a tcpTunnel create would be refused: accountLimited reports the latest
        // limit entry of any kind. So any sign of a limit, on the account or on a share, defers the remake.
        boolean limited = ov.has("accountLimited") && ov.get("accountLimited").isJsonPrimitive()
            && ov.get("accountLimited").getAsBoolean();
        if (!limited && ov.has("environments") && ov.get("environments").isJsonArray()) {
            for (var envEl : ov.getAsJsonArray("environments")) {
                JsonObject er = envEl.getAsJsonObject();
                if (er.has("limited") && er.get("limited").isJsonPrimitive() && er.get("limited").getAsBoolean()) limited = true;
                if (er.has("shares") && er.get("shares").isJsonArray()) {
                    for (var sh : er.getAsJsonArray("shares")) {
                        JsonObject so = sh.getAsJsonObject();
                        if (so.has("limited") && so.get("limited").isJsonPrimitive() && so.get("limited").getAsBoolean()) limited = true;
                    }
                }
            }
        }
        if (limited) {
            throw new IOException("zrok2 share '" + token + "' needs to be remade, but your account is over its data"
                + " limit, and zrok2 would not let the mod create the new share after deleting the old one. The share"
                + " was not touched; try again once the limit clears (see your account page at zrok.io)");
        }
    }

    /**
     * Writes the record of a create before zrok2 can hold the share or the grants, and returns the marker.
     * Every create gets its own marker in the share's target; clean-up reports a share only when the
     * overview shows this exact marker. Throws, writing nothing, when the ledger cannot take the record.
     */
    private String journalCreate(String token, boolean open, List<String> accessGrants, List<String> inDoubt)
            throws IOException {
        String marker = MARKER + ":" + Long.toHexString(java.util.concurrent.ThreadLocalRandom.current().nextLong());
        ledger.addPendingShare(new Zrok2Ledger.Pending(env.envZId(), token, marker, env.apiEndpoint(),
            System.currentTimeMillis()));
        try {
            ledger.setMaybeGrants(grantKey(token), inDoubt);
        } catch (IOException e) {
            ledger.removePendingCreate(env.envZId(), token, marker);
            throw e;
        }
        return marker;
    }

    /** The POST of a create journalled by {@link #journalCreate}. The record stays after any answer that leaves it unknown. */
    private String postCreate(String token, boolean open, List<String> accessGrants, String marker)
            throws IOException {
        String key = grantKey(token);
        List<String> wanted = open ? List.of() : normalize(accessGrants);
        String created;
        try {
            created = client.sharePrivateTcp(env.envZId(), token, marker, open, accessGrants);
        } catch (Zrok2Client.Zrok2Exception e) {
            if (definitelyRefused(e.status())) {
                ledger.removePendingCreate(env.envZId(), token, marker);
                ledger.clearMaybeGrants(key);
            }
            if (e.status() == 401 || e.status() == 503 || e.status() == 429) {
                throw friendly(Zrok2Limits.Op.SHARE, e, client, env.envZId(), null);
            }
            throw e;
        }
        ledger.setGrants(key, wanted);
        // A new share: grants a pre-release recorded under the bare token were on a share that is gone.
        ledger.retireBare(created);
        ZitiMc.LOG.info("Reserved zrok2 share '{}' ({} permission mode)", created, open ? "open" : "closed");
        return created;
    }

    /**
     * Adds the grants the player added and removes the ones they took off since the mod last
     * set them. Grants made outside the mod (the CLI, the web console) are left alone.
     */
    private void syncGrants(String token, List<String> accessGrants, java.util.function.BooleanSupplier stillWanted)
            throws IOException {
        List<String> wanted = normalize(accessGrants);
        String key = grantKey(token);
        List<String> confirmedBefore = ledger.grants(key);
        List<String> before = confirmedBefore == null ? List.of() : confirmedBefore;
        List<String> maybe = ledger.maybeGrants(key);
        warnBareRow(token);
        List<String> add = new ArrayList<>(wanted);
        add.removeAll(before);
        // Anything a request may have applied counts for revoking, but never as already done.
        List<String> everApplied = new ArrayList<>(before);
        maybe.stream().filter(m -> !everApplied.contains(m)).forEach(everApplied::add);
        List<String> remove = new ArrayList<>(everApplied);
        remove.removeAll(wanted);
        if (add.isEmpty() && remove.isEmpty()) return;
        // Recorded before the request, and the request refused if it cannot be: a grant zrok2 holds but the
        // mod never wrote down is one it cannot revoke later.
        // Grants being removed move from confirmed to in doubt in the same write: if the answer is lost, the
        // friend may be revoked, and putting them back in the list must grant them again.
        List<String> inDoubt = new ArrayList<>(maybe);
        add.stream().filter(x -> !inDoubt.contains(x)).forEach(inDoubt::add);
        remove.stream().filter(x -> !inDoubt.contains(x)).forEach(inDoubt::add);
        List<String> confirmedNow = new ArrayList<>(before);
        confirmedNow.removeAll(remove);
        ledger.setGrantState(key, confirmedBefore == null ? null : confirmedNow, inDoubt);
        // The last moment before the request: given up now, its intent is taken back and nothing is sent.
        if (!stillWanted.getAsBoolean()) {
            ledger.restoreGrantState(key, confirmedBefore, maybe);
            throw new ZitiMc.SupersededException();
        }
        try {
            client.updateAccessGrants(token, add, remove);
        } catch (Zrok2Client.Zrok2Exception e) {
            if (e.status() == 400 && !remove.isEmpty()) {
                // zrok2 looks up the addresses it is asked to remove too, and refuses the whole request when one has
                // no account. Redo it in parts: the additions, then each removal alone.
                if (!stillWanted.getAsBoolean()) {
                    // Given up while the batch was answered: its refusal changed nothing, so neither does this.
                    ledger.restoreGrantState(key, confirmedBefore, maybe);
                    throw new ZitiMc.SupersededException();
                }
                List<String> unconfirmed;
                try {
                    unconfirmed = applyInParts(token, add, remove, stillWanted);
                } catch (PartsStopped stopped) {
                    // Given up between requests. What was sent stays recorded: answered additions are confirmed,
                    // and removals that went out stay in doubt. What was never sent goes back to how it was. With
                    // no addition answered, a share with no confirmed row keeps none: an empty one would read as
                    // "this game knows every grant" and let a later remake through.
                    List<String> confirmed = new ArrayList<>(before);
                    if (stopped.addsDone) add.stream().filter(x -> !confirmed.contains(x)).forEach(confirmed::add);
                    confirmed.removeAll(stopped.removalsSent);
                    List<String> doubt = new ArrayList<>(maybe);
                    stopped.removalsSent.stream().filter(x -> !doubt.contains(x)).forEach(doubt::add);
                    ledger.restoreGrantState(key, confirmedBefore == null && !stopped.addsDone ? null : confirmed, doubt);
                    throw new ZitiMc.SupersededException();
                } catch (Zrok2Client.Zrok2Exception again) {
                    if (again.status() == 400) {
                        ledger.restoreGrantState(key, confirmedBefore, maybe);
                        throw new IOException("zrok2 refused the friend list for '" + token + "': every entry must be"
                            + " the email of a zrok2 account (" + again.getMessage() + ")", again);
                    }
                    throw again;
                }
                // What is confirmed is the wanted list; revocations zrok2 would not confirm stay in doubt.
                ledger.setGrantState(key, wanted, unconfirmed);
                // Counts only: the emails are friends' accounts, and players post this log.
                ZitiMc.LOG.info("zrok2 share '{}': allowed {} more friend(s), removed {}, {} removal(s) unconfirmed",
                    token, add.size(), remove.stream().filter(x -> !unconfirmed.contains(x)).count(), unconfirmed.size());
                return;
            }
            if (e.status() == 400) {
                // A definite refusal changed nothing: the journal goes back to what it said before this request,
                // so a mistyped address the player then removes is not requested for removal again.
                ledger.restoreGrantState(key, confirmedBefore, maybe);
                throw new IOException("zrok2 refused the friend list for '" + token + "': every entry must be"
                    + " the email of a zrok2 account (" + e.getMessage() + ")", e);
            }
            throw e;
        }
        ledger.setGrants(key, wanted);
        // Counts only: the emails are friends' accounts, and players post this log.
        ZitiMc.LOG.info("zrok2 share '{}': allowed {} more friend(s), removed {}", token, add.size(), remove.size());
    }

    /**
     * A 0.5.0 pre-release recorded grants under the bare share token. Such a row names a token, not a share: it may
     * be from a deleted share of another environment that reused the token, and revoking from it could take away a
     * grant the player made on this share with the zrok2 CLI. So the mod neither adds, removes nor trusts those
     * grants; they are left to the player, like grants made outside the mod, and the row stays in the ledger until
     * this game creates a share with that token (then the share it named is gone). Said once per token per run.
     */
    private void warnBareRow(String token) {
        List<String> bare = ledger.bareGrants(token);
        if (bare == null || bare.isEmpty() || !bareWarned.add(token)) return;
        // Counts only: the emails are friends' accounts, and players post this log.
        ZitiMc.LOG.warn("An earlier 0.5.0 test build recorded {} friend(s) for zrok2 share '{}' without saying which"
            + " share they were set on, so the mod leaves them alone. Anyone you took off the list since then may"
            + " still be allowed: check with the zrok2 web console, or remove them with `zrok2 modify share {}"
            + " --remove-access-grant <email>`. The list is under grants.{} in zrok2-ledger.json",
            bare.size(), token, token, token);
    }

    private final java.util.Set<String> bareWarned = ConcurrentHashMap.newKeySet();

    /**
     * The additions in one request, then each removal in its own. A removal zrok2 answers with 400 is an address
     * with no account, so it holds no grant: it is dropped with a warning. Any other failure is thrown, and the
     * journal still lists everything in doubt.
     */
    private List<String> applyInParts(String token, List<String> add, List<String> remove,
                                      java.util.function.BooleanSupplier stillWanted) throws IOException {
        if (!add.isEmpty()) client.updateAccessGrants(token, add, List.of());
        List<String> unconfirmed = new ArrayList<>();
        List<String> sent = new ArrayList<>();
        for (String r : remove) {
            // Asked before each request, so a start given up mid-way sends nothing more.
            if (!stillWanted.getAsBoolean()) throw new PartsStopped(!add.isEmpty(), sent);
            sent.add(r);
            try {
                client.updateAccessGrants(token, List.of(), List.of(r));
            } catch (Zrok2Client.Zrok2Exception e) {
                if (e.status() != 400) throw e;
                // zrok2 answers 400 both for an address with no account (no grant to revoke) and for a failed
                // account lookup, so the revocation cannot be called done. It stays in the journal for the next try.
                unconfirmed.add(r);
                ZitiMc.LOG.warn("zrok2 refused to revoke '{}' on '{}' ({}). Either there is no zrok2 account by that"
                    + " address, or the lookup failed and the friend may still have access. The mod keeps trying at"
                    + " each start; to revoke now, use the zrok2 web console", r, token, e.getMessage());
            }
        }
        return unconfirmed;
    }

    /** {@link #applyInParts} stopped because its start was given up; says which requests went out. */
    private static final class PartsStopped extends IOException {
        final boolean addsDone;
        final List<String> removalsSent;

        PartsStopped(boolean addsDone, List<String> removalsSent) {
            super("given up between requests");
            this.addsDone = addsDone;
            this.removalsSent = List.copyOf(removalsSent);
        }
    }

    /**
     * Grants are recorded per environment and token. A share with the same token in another
     * environment (after the environment was reset) is another share, and the mod must not
     * revoke grants there from what it set on the old one. zrok2 cannot list a share's grants,
     * so grants changed outside the mod are not seen.
     */
    private String grantKey(String token) {
        return env.envZId() + "/" + token;
    }

    private static List<String> normalize(List<String> emails) {
        if (emails == null) return List.of();
        return emails.stream()
            .map(e -> e == null ? "" : e.trim().toLowerCase(Locale.ROOT))
            .filter(e -> !e.isEmpty())
            .distinct()
            .toList();
    }

    /**
     * Removes every access this game created. Called on game exit, so the calls run at the
     * same time and the whole thing gives up after {@link #RELEASE_TIMEOUT}; what is left
     * stays in the ledger and the next start removes it. Reserved shares stay.
     */
    public void releaseAll() {
        Map<String, String> toRelease = Map.copyOf(accesses);
        accesses.clear();
        accessMadeAt.clear();
        if (toRelease.isEmpty()) return;
        List<Thread> workers = new ArrayList<>();
        toRelease.forEach((shareToken, frontendToken) -> {
            Thread t = new Thread(() -> {
                try {
                    client.unaccess(env.envZId(), shareToken, frontendToken, RELEASE_TIMEOUT);
                    ledger.removeAccess(shareToken, frontendToken);
                    ZitiMc.LOG.info("zrok2 access to '{}' removed", shareToken);
                } catch (IOException e) {
                    // A 404 is not proof it is gone: the record stays for the start-up check against the overview.
                    if (gone(e)) ledger.orphanAccess(env.apiEndpoint(), shareToken, frontendToken);
                    ZitiMc.LOG.warn("Failed to remove zrok2 access to '{}': {}", shareToken, e.getMessage());
                }
            }, "zrok2-unaccess");
            t.setDaemon(true);
            t.start();
            workers.add(t);
        });
        long deadline = System.nanoTime() + RELEASE_TIMEOUT.toNanos();
        for (Thread t : workers) {
            long left = deadline - System.nanoTime();
            if (left <= 0) break;
            try {
                t.join(Math.max(1, TimeUnit.NANOSECONDS.toMillis(left)));
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                break;
            }
        }
    }

    /** A record touched within this long may belong to a create the controller has not committed yet. */
    private static final long RACE_MS = TimeUnit.MINUTES.toMillis(10);

    /**
     * Cleans up after a crashed or killed game. It only deletes what it can identify exactly, and
     * keeps a record, and says so, for everything else.
     *
     * <p>Accesses: the ones the ledger could not remove before (the last run's live ones are moved
     * to that list) are removed in the environment and on the controller that made them. A 404
     * drops the record only when an overview from that controller lists the environment and not
     * the frontend. A crash between the access POST and the ledger write leaves an access with no
     * record; its bind address is the marker plus the id of the run that made it, so the overview
     * shows it and it is removed. Other games' accesses carry other ids and stay.
     *
     * <p>Shares: zrok2's /unshare has no way to say which share it means beyond environment and
     * token, so another game or the CLI could have replaced the share between the overview and
     * the delete. The mod therefore never deletes a share on its own. A share the game started to
     * create and never saved to the config is reported, with the command to delete it, when the
     * overview shows the exact per-create marker the ledger recorded.
     *
     * <p>A record is dropped only when the overview from the same controller listed its
     * environment, it is older than {@link #RACE_MS}, and nothing is left to do for it.
     */
    private void removeLeftovers(String keepShareToken) {
        int removed = 0;
        int failed = 0;
        String api = env.apiEndpoint();
        List<Zrok2Ledger.Run> earlierRuns = ledger.previousRuns();
        List<Zrok2Ledger.Pending> pending = new ArrayList<>(ledger.pendingShares());
        // A pending share the config names was saved: not a leftover.
        for (Zrok2Ledger.Pending p : new ArrayList<>(pending)) {
            if (keepShareToken != null && !keepShareToken.isEmpty() && p.token().equals(keepShareToken)) {
                ledger.removePendingShare(p.env(), p.token());
                pending.remove(p);
            }
        }
        ledger.archiveAccesses();
        ledger.setEnv(env.envZId());
        runId = ledger.startRun(env.envZId(), api);

        JsonObject overview = null;
        try {
            overview = client.overview();
        } catch (IOException | RuntimeException e) {
            ZitiMc.LOG.info("Could not list zrok2 resources to look for leftovers: {}", e.getMessage());
        }
        java.util.Set<String> envsSeen = overview == null ? java.util.Set.of() : environmentsIn(overview);
        java.util.Set<String> frontendsSeen = overview == null ? java.util.Set.of() : frontendsIn(overview);

        for (Zrok2Ledger.Orphan o : ledger.orphans()) {
            if (!o.api().equals(api) && !o.api().isEmpty()) continue; // another controller: not ours to ask
            try {
                client.unaccess(o.env(), o.share(), o.frontend());
                removed++;
                ledger.removeOrphan(o);
                ZitiMc.LOG.info("Removed leftover zrok2 access {} to '{}'", o.frontend(), o.share());
            } catch (IOException ioe) {
                if (gone(ioe) && envsSeen.contains(o.env()) && !frontendsSeen.contains(o.frontend())) {
                    ledger.removeOrphan(o);
                    continue;
                }
                failed++;
                ZitiMc.LOG.info("Leftover zrok2 access {} not removed: {}", o.frontend(), ioe.getMessage());
            }
        }

        // Shares to report: "environment/token".
        java.util.List<String> manual = new ArrayList<>();
        java.util.Set<String> matchedRuns = new java.util.HashSet<>();
        if (overview != null && (!earlierRuns.isEmpty() || !pending.isEmpty())) {
            int[] r = reconcile(overview, earlierRuns, pending, manual, matchedRuns);
            removed += r[0];
            failed += r[1];
            long now = System.currentTimeMillis();
            for (Zrok2Ledger.Run run : earlierRuns) {
                // A run from an earlier build has no environment or controller: any overview could be from the
                // wrong account, so it is retired only once an access of that run was found and removed.
                boolean legacy = run.env().isEmpty();
                boolean seen = legacy ? matchedRuns.contains(run.id())
                    : run.api().equals(api) && envsSeen.contains(run.env());
                if (seen && now - run.at() > RACE_MS && r[1] == 0) ledger.retireRun(run.id());
            }
            for (Zrok2Ledger.Pending p : pending) {
                boolean seen = !p.env().isEmpty() && (p.api().isEmpty() || p.api().equals(api))
                    && envsSeen.contains(p.env());
                boolean stillThere = manual.contains(p.env() + "/" + p.token());
                if (seen && !stillThere && now - p.at() > RACE_MS) ledger.removePendingCreate(p.env(), p.token(), p.marker());
            }
        }
        // One short line: the toast does not wrap. The full text is in the log.
        StringBuilder note = new StringBuilder();
        if (removed > 0) {
            note.append("Removed ").append(removed).append(" leftover ").append(removed == 1 ? "item. " : "items. ");
        }
        if (!manual.isEmpty()) {
            note.append("Leftover share: see latest.log for cleanup.");
            ZitiMc.LOG.info("A zrok2 share the game was creating when it stopped may still be in your account"
                + " (controller {}). If you do not use it, delete it against that zrok account (the one whose token"
                + " the mod used; with the CLI it must be enabled for that controller) or in its web console:", api);
            for (String m : manual) {
                int slash = m.indexOf('/');
                ZitiMc.LOG.info("    zrok2 delete share {} --envzid {}", m.substring(slash + 1), m.substring(0, slash));
            }
        }
        if (failed > 0) {
            ZitiMc.LOG.info("{} leftover zrok2 item(s) could not be removed; kept for the next start", failed);
        }
        if (note.length() > 0) {
            cleanupNotice = note.toString().trim();
            ZitiMc.LOG.info(cleanupNotice);
        }
    }

    private static java.util.Set<String> environmentsIn(JsonObject overview) {
        java.util.Set<String> out = new java.util.HashSet<>();
        if (!overview.has("environments") || !overview.get("environments").isJsonArray()) return out;
        for (var envEl : overview.getAsJsonArray("environments")) {
            JsonObject er = envEl.getAsJsonObject();
            if (er.has("environment") && er.get("environment").isJsonObject()) {
                out.add(Zrok2Environment.string(er.getAsJsonObject("environment"), "zId"));
            }
        }
        return out;
    }

    private static java.util.Set<String> frontendsIn(JsonObject overview) {
        java.util.Set<String> out = new java.util.HashSet<>();
        if (!overview.has("environments") || !overview.get("environments").isJsonArray()) return out;
        for (var envEl : overview.getAsJsonArray("environments")) {
            JsonObject er = envEl.getAsJsonObject();
            if (er.has("frontends") && er.get("frontends").isJsonArray()) {
                for (var fe : er.getAsJsonArray("frontends")) {
                    out.add(Zrok2Environment.string(fe.getAsJsonObject(), "frontendToken"));
                }
            }
        }
        return out;
    }

    /**
     * Removes the accesses of this folder's earlier runs that the overview lists. One whose
     * removal fails goes to the ledger's unresolved list. Pending shares found with their exact
     * marker are only reported (added to {@code manual}).
     *
     * @return {removed, failed}
     */
    private int[] reconcile(JsonObject overview, List<Zrok2Ledger.Run> earlierRuns,
                            List<Zrok2Ledger.Pending> pending, List<String> manual,
                            java.util.Set<String> matchedRuns) {
        int removed = 0;
        int failed = 0;
        if (!overview.has("environments") || !overview.get("environments").isJsonArray()) return new int[] {0, 0};
        java.util.Set<String> runIds = new java.util.HashSet<>();
        earlierRuns.forEach(r -> runIds.add(r.id()));
        for (var envEl : overview.getAsJsonArray("environments")) {
            JsonObject er = envEl.getAsJsonObject();
            JsonObject environment = er.has("environment") && er.get("environment").isJsonObject()
                ? er.getAsJsonObject("environment") : new JsonObject();
            String envZId = Zrok2Environment.string(environment, "zId");
            if (envZId.isEmpty()) continue;
            if (er.has("frontends") && er.get("frontends").isJsonArray()) {
                for (var feEl : er.getAsJsonArray("frontends")) {
                    JsonObject fe = feEl.getAsJsonObject();
                    String bind = Zrok2Environment.string(fe, "bindAddress");
                    String runOf = earlierRunOf(bind, runIds);
                    if (runOf == null) continue;
                    String share = Zrok2Environment.string(fe, "shareToken");
                    String frontend = Zrok2Environment.string(fe, "frontendToken");
                    try {
                        client.unaccess(envZId, share, frontend);
                        removed++;
                        matchedRuns.add(runOf);
                        ZitiMc.LOG.info("Removed orphaned zrok2 access {} to '{}' ({})", frontend, share, bind);
                    } catch (IOException ioe) {
                        failed++;
                        ledger.addOrphan(new Zrok2Ledger.Orphan(envZId, env.apiEndpoint(), share, frontend));
                        ZitiMc.LOG.info("Orphaned zrok2 access {} not removed: {}", frontend, ioe.getMessage());
                    }
                }
            }
            if (er.has("shares") && er.get("shares").isJsonArray()) {
                for (var shEl : er.getAsJsonArray("shares")) {
                    JsonObject sh = shEl.getAsJsonObject();
                    String token = Zrok2Environment.string(sh, "shareToken");
                    String target = Zrok2Environment.string(sh, "target");
                    for (Zrok2Ledger.Pending p : pending) {
                        if (!p.env().equals(envZId) || !p.token().equals(token)) continue;
                        // An older record has no marker: the share may be one the player chose to keep.
                        if (p.marker().isEmpty() || p.marker().equals(target)) {
                            if (!manual.contains(envZId + "/" + token)) manual.add(envZId + "/" + token);
                            ZitiMc.LOG.info("zrok2 share '{}' may be a leftover of a game that stopped while creating it;"
                                + " not deleting it automatically", token);
                        }
                    }
                }
            }
        }
        return new int[] {removed, failed};
    }

    /** The id of the earlier run that made an access with this bind address, or null when it is not ours. */
    private static String earlierRunOf(String bindAddress, java.util.Set<String> runIds) {
        String prefix = MARKER + ":";
        if (bindAddress == null || !bindAddress.startsWith(prefix)) return null;
        String id = bindAddress.substring(prefix.length());
        return runIds.contains(id) ? id : null;
    }

    private static String hostName() {
        try {
            return InetAddress.getLocalHost().getHostName();
        } catch (IOException e) {
            return MARKER;
        }
    }
}
