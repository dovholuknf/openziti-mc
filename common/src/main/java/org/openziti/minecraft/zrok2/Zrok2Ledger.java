package org.openziti.minecraft.zrok2;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.openziti.minecraft.ZitiMc;
import org.openziti.minecraft.identity.PrivateFiles;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Records the zrok2 accesses this game made, in a file in the game folder.
 * After a crash, the next start reads the file and removes exactly those, and nothing
 * that another game or the zrok2 CLI made on the same environment.
 *
 * <p>It also records the access grants the mod last set on each share it hosts. The zrok2
 * API cannot list a share's grants, so this is how the mod knows which ones to remove
 * when the player takes a friend off the list.
 *
 * <p>The game holds a file lock for its whole run. A second game started from the same
 * folder cannot get the lock; it then keeps its records in memory only, so it never
 * removes the first game's accesses. It must not reconcile grants from its empty records
 * either, so hosting a closed share first {@link #claim claims} the lock, and is refused
 * while the other game holds it.
 */
final class Zrok2Ledger {

    private final Path file;
    private boolean owned;
    private final Map<String, String> accesses = new LinkedHashMap<>();
    /** The controller each recorded access was made on, by share token. Absent for accesses of an earlier build. */
    private final Map<String, String> accessApis = new LinkedHashMap<>();
    private final Map<String, List<String>> grants = new LinkedHashMap<>();
    /** Grants a request may have applied without the mod knowing; revoked like confirmed ones, never skipped as "done". */
    private final Map<String, List<String>> maybeGrants = new LinkedHashMap<>();
    private String envZId = "";
    /** Accesses that could not be removed yet, in any environment. Dropped only once removed or gone. */
    private final List<Orphan> orphans = new ArrayList<>();
    /** This folder's runs. A run is dropped only once zrok2 is known to hold nothing of it. */
    private final List<Run> runs = new ArrayList<>();
    /** Shares the game started creating and has not yet saved to the config. */
    private final List<Pending> pending = new ArrayList<>();

    record Orphan(String env, String api, String share, String frontend) {}

    record Run(String id, String env, String api, long at) {}

    /** {@code marker} is written into the share's target, so the overview shows which create made it. */
    record Pending(String env, String token, String marker, String api, long at) {}

    /** Kept open for the whole run so the lock holds. */
    @SuppressWarnings("unused")
    private FileChannel lockChannel;

    private Zrok2Ledger(Path file, FileChannel lockChannel, boolean owned) {
        this.file = file;
        this.lockChannel = lockChannel;
        this.owned = owned;
    }

    static Zrok2Ledger open(Path dir) {
        Path file = dir.resolve("zrok2-ledger.json");
        try {
            Files.createDirectories(dir);
            FileChannel ch = FileChannel.open(dir.resolve("zrok2-ledger.lock"),
                StandardOpenOption.CREATE, StandardOpenOption.WRITE);
            FileLock lock = ch.tryLock();
            if (lock == null) {
                ch.close();
                ZitiMc.LOG.info("Another game in this folder owns {}; not recording zrok2 resources to disk", file);
                return new Zrok2Ledger(file, null, false);
            }
            Zrok2Ledger ledger = new Zrok2Ledger(file, ch, true);
            ledger.read();
            return ledger;
        } catch (IOException e) {
            ZitiMc.LOG.warn("Cannot open {}; not recording zrok2 resources to disk: {}", file, e.getMessage());
            return new Zrok2Ledger(file, null, false);
        }
    }

    /**
     * True when this game holds the lock and so reads and writes the file. A game that started while another held it
     * tries again here; on success the file's records are read in (what this game recorded since wins) and written.
     */
    synchronized boolean claim() {
        if (owned) return true;
        FileChannel ch = null;
        try {
            Files.createDirectories(file.getParent());
            ch = FileChannel.open(file.resolveSibling("zrok2-ledger.lock"), StandardOpenOption.CREATE,
                StandardOpenOption.WRITE);
            FileLock lock = ch.tryLock();
            if (lock == null) {
                ch.close();
                return false;
            }
        } catch (IOException | RuntimeException e) {
            try {
                if (ch != null) ch.close();
            } catch (IOException ignored) {
                // nothing to release
            }
            ZitiMc.LOG.warn("Cannot lock {}: {}", file, e.getMessage());
            return false;
        }
        lockChannel = ch;
        owned = true;
        // The accesses in the file are the last owner's, a game that has exited (its lock is free). Archived with
        // their own environment and controller before anything else, as a start does, so a new access to the same
        // share never writes over one and leaves it in zrok2 with no record.
        Map<String, String> mine = new LinkedHashMap<>(accesses);
        Map<String, String> mineApis = new LinkedHashMap<>(accessApis);
        String fileEnv = "";
        Map<String, String> fileApis = new LinkedHashMap<>();
        if (Files.isRegularFile(file)) {
            try {
                JsonObject o = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
                fileEnv = Zrok2Environment.string(o, "envZId");
                if (o.has("accessApis")) {
                    o.getAsJsonObject("accessApis").entrySet().forEach(e -> fileApis.put(e.getKey(), e.getValue().getAsString()));
                }
            } catch (RuntimeException | IOException e) {
                // read() below says it is unreadable
            }
        }
        read();
        String archiveEnv = fileEnv.isEmpty() ? envZId : fileEnv;
        accesses.forEach((share, frontend) -> {
            if (frontend.equals(mine.get(share)) || archiveEnv.isEmpty()) return;
            addNew(orphans, new Orphan(archiveEnv, fileApis.getOrDefault(share, ""), share, frontend));
        });
        accesses.clear();
        accesses.putAll(mine);
        accessApis.clear();
        accessApis.putAll(mineApis);
        write();
        ZitiMc.LOG.info("This game now owns {}", file);
        return true;
    }

    /** The environment the previous run recorded its accesses in. Empty when none. */
    synchronized String leftoverEnvZId() {
        return envZId;
    }

    /** What a previous run left behind, keyed by share token. */
    synchronized Map<String, String> leftoverAccesses() {
        return Map.copyOf(accesses);
    }

    synchronized List<Run> previousRuns() {
        return List.copyOf(runs);
    }

    /** Starts a new run; returns its id. */
    synchronized String startRun(String env, String api) {
        String id = Long.toHexString(java.util.concurrent.ThreadLocalRandom.current().nextLong() & 0xffffffffffL);
        runs.add(new Run(id, env, api, System.currentTimeMillis()));
        write();
        return id;
    }

    /** Marks the run as active now: an access POST may be in flight, and a restart must not retire the run yet. */
    synchronized void touchRun(String id) throws IOException {
        requireRecording();
        List<Run> before = new ArrayList<>(runs);
        for (int i = 0; i < runs.size(); i++) {
            Run r = runs.get(i);
            if (r.id().equals(id)) runs.set(i, new Run(r.id(), r.env(), r.api(), System.currentTimeMillis()));
        }
        if (!write()) {
            runs.clear();
            runs.addAll(before);
            throw new IOException("cannot write " + file + "; not making an access the mod could not clean up"
                + " after a crash");
        }
    }

    synchronized void retireRun(String id) {
        if (runs.removeIf(r -> r.id().equals(id))) write();
    }

    synchronized List<Pending> pendingShares() {
        return List.copyOf(pending);
    }

    /**
     * Records that a share is about to be created. A ledger this game owns must take the record,
     * or the caller must not create the share: a crash would leave one nobody can find.
     */
    synchronized void addPendingShare(Pending p) throws IOException {
        requireRecording();
        pending.add(p);
        if (!write()) {
            pending.remove(p);
            throw new IOException("cannot write " + file + "; not creating a share the mod could not clean up"
                + " after a crash");
        }
    }

    synchronized void removePendingShare(String env, String token) {
        if (pending.removeIf(p -> p.env().equals(env) && p.token().equals(token))) write();
    }

    /**
     * Removes only the record of one create, found by its marker. Another record for the same token, such as the
     * live share of an abandoned start, stays: start-up recovery still needs it.
     */
    synchronized void removePendingCreate(String env, String token, String marker) {
        if (pending.removeIf(p -> p.env().equals(env) && p.token().equals(token) && p.marker().equals(marker))) write();
    }

    /** True when the ledger can record a new resource: this game owns it and its last write worked. */
    synchronized boolean recording() {
        return owned && lastWriteOk;
    }

    /** Throws unless {@link #recording()}: a resource made without a record outlives a crash. */
    synchronized void requireRecording() throws IOException {
        if (!owned && !claim()) {
            throw new IOException("another game in this folder is using zrok2, so this one cannot record what it"
                + " creates for clean-up after a crash. Close the other game, or use a separate game folder");
        }
        if (!lastWriteOk) {
            throw new IOException("cannot write " + file + " in the game folder, so the mod could not clean up"
                + " after a crash; fix the folder's permissions and try again");
        }
    }

    /** Moves the live accesses of the last run into the unresolved list; they are retried at start. */
    synchronized void archiveAccesses() {
        // Each keeps the controller that made it; an access from an earlier build has none recorded, and an
        // orphan with no controller is tried on whichever controller the next start talks to.
        accesses.forEach((share, frontend) -> {
            if (!envZId.isEmpty()) orphans.add(new Orphan(envZId, accessApis.getOrDefault(share, ""), share, frontend));
        });
        accesses.clear();
        accessApis.clear();
        write();
    }

    synchronized List<Orphan> orphans() {
        return List.copyOf(orphans);
    }

    synchronized void addOrphan(Orphan o) {
        if (!orphans.contains(o)) orphans.add(o);
        write();
    }

    synchronized void removeOrphan(Orphan o) {
        if (orphans.remove(o)) write();
    }

    /** A live access that could not be removed: keep it for the next start. */
    synchronized void orphanAccess(String api, String shareToken, String frontendToken) {
        if (accesses.remove(shareToken, frontendToken)) accessApis.remove(shareToken);
        if (!envZId.isEmpty()) {
            Orphan o = new Orphan(envZId, api, shareToken, frontendToken);
            if (!orphans.contains(o)) orphans.add(o);
        }
        write();
    }

    synchronized void setEnv(String envZId) {
        this.envZId = envZId;
        write();
    }

    /**
     * The access grants the mod last set on a share, or null when it never did. Keyed by
     * environment and token; a key from before that (a bare token) is read by {@link #bareGrants}.
     */
    synchronized List<String> grants(String shareToken) {
        List<String> g = grants.get(shareToken);
        return g == null ? null : List.copyOf(g);
    }

    /**
     * The grants a 0.5.0 pre-release recorded under the bare share token, before grants were keyed by environment,
     * or null. Such a row does not say which share it was set on (another environment may have reused the token), so
     * it is only reported to the player, never applied, and is retired by {@link #retireBare} once this game creates
     * a share with that token.
     */
    synchronized List<String> bareGrants(String shareToken) {
        if (shareToken.contains("/")) return null;
        List<String> g = grants.get(shareToken);
        return g == null ? null : List.copyOf(g);
    }

    /** Drops the bare-token row of {@code shareToken}, once its grants are reconciled or its share is gone. */
    synchronized void retireBare(String shareToken) {
        if (!shareToken.contains("/") && grants.remove(shareToken) != null) write();
    }

    /** Grants a request may have applied; see {@link #maybeGrants}. */
    synchronized List<String> maybeGrants(String shareToken) {
        List<String> g = maybeGrants.get(shareToken);
        return g == null ? List.of() : List.copyOf(g);
    }

    /** Records, before the request, grants it may apply. Throws when the record cannot be written. */
    synchronized void setMaybeGrants(String shareToken, List<String> emails) throws IOException {
        List<String> before = maybeGrants.get(shareToken);
        maybeGrants.put(shareToken, new ArrayList<>(emails));
        if (!write()) {
            if (before == null) maybeGrants.remove(shareToken);
            else maybeGrants.put(shareToken, before);
            throw new IOException("cannot write " + file + "; not changing the friend list without a record of it");
        }
    }

    /**
     * Records, before a friend-list request, what is confirmed and what is in doubt, in one write. Throws
     * (and changes nothing) when it cannot be written. {@code confirmed} null means "never set by the mod".
     */
    synchronized void setGrantState(String shareToken, List<String> confirmed, List<String> maybe) throws IOException {
        List<String> beforeConfirmed = grants.get(shareToken);
        List<String> beforeMaybe = maybeGrants.get(shareToken);
        putOrRemove(grants, shareToken, confirmed);
        putOrRemove(maybeGrants, shareToken, maybe == null || maybe.isEmpty() ? null : maybe);
        if (!write()) {
            putOrRemove(grants, shareToken, beforeConfirmed);
            putOrRemove(maybeGrants, shareToken, beforeMaybe);
            throw new IOException("cannot write " + file + "; not changing the friend list without a record of it");
        }
    }

    /** The request was definitely refused: put the journal back as it was before it. Best effort. */
    synchronized void restoreGrantState(String shareToken, List<String> confirmed, List<String> maybe) {
        putOrRemove(grants, shareToken, confirmed);
        putOrRemove(maybeGrants, shareToken, maybe == null || maybe.isEmpty() ? null : maybe);
        write();
    }

    private static void putOrRemove(Map<String, List<String>> m, String key, List<String> v) {
        if (v == null) m.remove(key);
        else m.put(key, new ArrayList<>(v));
    }

    /** The request succeeded: these are the grants now, and nothing is in doubt. Throws if not recorded. */
    synchronized void setGrants(String shareToken, List<String> emails) throws IOException {
        grants.put(shareToken, new ArrayList<>(emails));
        maybeGrants.remove(shareToken);
        if (!write()) throw new IOException("cannot write " + file + "; the friend list is not recorded");
    }

    /** The request was refused: forget what was in doubt. */
    synchronized void clearMaybeGrants(String shareToken) {
        if (maybeGrants.remove(shareToken) != null) write();
    }

    /** The access recorded for {@code shareToken}, or null. */
    synchronized String access(String shareToken) {
        return accesses.get(shareToken);
    }

    synchronized void addAccess(String api, String shareToken, String frontendToken) {
        accesses.put(shareToken, frontendToken);
        accessApis.put(shareToken, api);
        write();
    }

    /** Removes the record of {@code frontendToken}; a newer access to the same share stays. */
    synchronized void removeAccess(String shareToken, String frontendToken) {
        if (accesses.remove(shareToken, frontendToken)) {
            accessApis.remove(shareToken);
            write();
        }
    }

    private void read() {
        if (!Files.isRegularFile(file)) return;
        try {
            JsonObject o = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
            // Also read by claim(), into what this game recorded meanwhile: that wins, and nothing is added twice.
            if (envZId.isEmpty() && o.has("envZId")) envZId = o.get("envZId").getAsString();
            if (o.has("runs")) {
                for (JsonElement v : o.getAsJsonArray("runs")) {
                    if (v.isJsonPrimitive()) {
                        // Written by an earlier build: only the id is known. Kept so the overview can still match it.
                        addNew(runs, new Run(v.getAsString(), "", "", 0));
                    } else if (v.isJsonObject()) {
                        JsonObject r = v.getAsJsonObject();
                        addNew(runs, new Run(Zrok2Environment.string(r, "id"), Zrok2Environment.string(r, "env"),
                            Zrok2Environment.string(r, "api"), r.has("at") ? r.get("at").getAsLong() : 0));
                    }
                }
            }
            if (o.has("pendingShares")) {
                for (JsonElement v : o.getAsJsonArray("pendingShares")) {
                    if (v.isJsonPrimitive()) {
                        // Written by an earlier build: "env/token", no per-create marker. Kept for manual clean-up.
                        String key = v.getAsString();
                        int slash = key.indexOf('/');
                        addNew(pending, new Pending(slash < 0 ? "" : key.substring(0, slash),
                            slash < 0 ? key : key.substring(slash + 1), "", "", 0));
                    } else if (v.isJsonObject()) {
                        JsonObject r = v.getAsJsonObject();
                        addNew(pending, new Pending(Zrok2Environment.string(r, "env"), Zrok2Environment.string(r, "token"),
                            Zrok2Environment.string(r, "marker"), Zrok2Environment.string(r, "api"),
                            r.has("at") ? r.get("at").getAsLong() : 0));
                    }
                }
            }
            if (o.has("orphans")) {
                for (JsonElement v : o.getAsJsonArray("orphans")) {
                    JsonObject r = v.getAsJsonObject();
                    addNew(orphans, new Orphan(Zrok2Environment.string(r, "env"), Zrok2Environment.string(r, "api"),
                        Zrok2Environment.string(r, "share"), Zrok2Environment.string(r, "frontend")));
                }
            }
            if (o.has("maybeGrants")) {
                for (Map.Entry<String, JsonElement> e : o.getAsJsonObject("maybeGrants").entrySet()) {
                    List<String> emails = new ArrayList<>();
                    e.getValue().getAsJsonArray().forEach(v -> emails.add(v.getAsString()));
                    maybeGrants.putIfAbsent(e.getKey(), emails);
                }
            }
            if (o.has("accessRows")) {
                // Written by a 0.5.0 development build: one row per access, each with its environment.
                for (JsonElement v : o.getAsJsonArray("accessRows")) {
                    JsonObject r = v.getAsJsonObject();
                    Orphan a = new Orphan(Zrok2Environment.string(r, "env"), "", Zrok2Environment.string(r, "share"),
                        Zrok2Environment.string(r, "frontend"));
                    if (!a.env().isEmpty() && !orphans.contains(a)) orphans.add(a);
                }
            }
            if (o.has("accesses")) {
                for (Map.Entry<String, JsonElement> e : o.getAsJsonObject("accesses").entrySet()) {
                    accesses.putIfAbsent(e.getKey(), e.getValue().getAsString());
                }
            }
            if (o.has("accessApis")) {
                for (Map.Entry<String, JsonElement> e : o.getAsJsonObject("accessApis").entrySet()) {
                    accessApis.putIfAbsent(e.getKey(), e.getValue().getAsString());
                }
            }
            if (o.has("grants")) {
                for (Map.Entry<String, JsonElement> e : o.getAsJsonObject("grants").entrySet()) {
                    List<String> emails = new ArrayList<>();
                    e.getValue().getAsJsonArray().forEach(v -> emails.add(v.getAsString()));
                    grants.putIfAbsent(e.getKey(), emails);
                }
            }
        } catch (RuntimeException | IOException e) {
            ZitiMc.LOG.warn("Ignoring unreadable {}: {}", file, e.getMessage());
        }
    }

    private static <T> void addNew(List<T> list, T item) {
        if (!list.contains(item)) list.add(item);
    }

    private boolean lastWriteOk = true;

    private boolean write() {
        if (!owned) return false;
        JsonObject o = new JsonObject();
        o.addProperty("envZId", envZId);
        JsonObject a = new JsonObject();
        accesses.forEach(a::addProperty);
        o.add("accesses", a);
        JsonObject aa = new JsonObject();
        accessApis.forEach(aa::addProperty);
        o.add("accessApis", aa);
        JsonObject g = new JsonObject();
        grants.forEach((share, emails) -> {
            JsonArray arr = new JsonArray();
            emails.forEach(arr::add);
            g.add(share, arr);
        });
        o.add("grants", g);
        JsonArray r = new JsonArray();
        runs.forEach(x -> {
            JsonObject j = new JsonObject();
            j.addProperty("id", x.id());
            j.addProperty("env", x.env());
            j.addProperty("api", x.api());
            j.addProperty("at", x.at());
            r.add(j);
        });
        o.add("runs", r);
        JsonArray p = new JsonArray();
        pending.forEach(x -> {
            JsonObject j = new JsonObject();
            j.addProperty("env", x.env());
            j.addProperty("token", x.token());
            j.addProperty("marker", x.marker());
            j.addProperty("api", x.api());
            j.addProperty("at", x.at());
            p.add(j);
        });
        o.add("pendingShares", p);
        JsonArray orph = new JsonArray();
        orphans.forEach(x -> {
            JsonObject j = new JsonObject();
            j.addProperty("env", x.env());
            j.addProperty("api", x.api());
            j.addProperty("share", x.share());
            j.addProperty("frontend", x.frontend());
            orph.add(j);
        });
        o.add("orphans", orph);
        JsonObject mg = new JsonObject();
        maybeGrants.forEach((share, emails) -> {
            JsonArray arr = new JsonArray();
            emails.forEach(arr::add);
            mg.add(share, arr);
        });
        o.add("maybeGrants", mg);
        // Owner-only, as it names friends' accounts and accesses: written to a private temp file beside it and moved
        // over it, so a crash mid-write leaves the last good ledger and never a truncated one.
        try {
            PrivateFiles.write(file, o.toString());
            lastWriteOk = true;
        } catch (IOException e) {
            lastWriteOk = false;
            ZitiMc.LOG.warn("Cannot write {}: {}", file, e.getMessage());
        }
        return lastWriteOk;
    }
}
