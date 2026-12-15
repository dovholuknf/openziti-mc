package org.openziti.minecraft.upgrade;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.openziti.minecraft.ZitiMc;
import org.openziti.minecraft.config.ZitiMcConfig;
import org.openziti.minecraft.identity.PrivateFiles;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

/**
 * One-time upgrade of a 0.4.x install to the 0.5.0 format, run at the start of {@link ZitiMc#init()}.
 *
 * <p>0.4.x kept {@code config/openziti.json} with three keys ({@code identityPath}, {@code serverEnabled},
 * {@code serviceName}), the identity JSON it names (default {@code config/openziti/identity.json}), and server
 * entries in {@code servers.dat} that 0.4.x dialed over OpenZiti when their host was a dotless name. 0.5.0 reads all
 * of these as they are, but:
 * <ul>
 *   <li>the Open to LAN screen picks a network, remembered as {@code lanNetwork} (default Internet / LAN). A 0.4.x
 *       install with {@code serverEnabled} hosted every LAN world on OpenZiti, so it gets {@code lanNetwork=openziti};</li>
 *   <li>a server entry now stores its network, and an untagged one is guessed from its address. Each 0.4.x entry
 *       whose host is a service name is tagged OpenZiti ({@link ServerListFile});</li>
 *   <li>the config is rewritten with every 0.5.0 key.</li>
 * </ul>
 *
 * <p>Before anything is written, the originals are copied untouched, owner-only, to
 * {@code config/openziti/backup-0.4.x-<time>/}. The copy is made in a {@code .partial} folder and renamed when
 * complete, so a crash never leaves a half backup that looks whole. The originals are never moved or deleted.
 *
 * <p>{@code config/openziti/upgrade.json} records the result. Once the backup is made, and before any live file is
 * changed, it is written with {@code "state": "upgrading"} and the backup's path; it says {@code "done"} only after the
 * upgraded config is saved. A start that finds {@code upgrading} (or no marker but a complete backup) finishes the
 * upgrade: the backup is reused, a config the earlier try left unreadable is put back from it, and every step only
 * sets values, so running it twice gives the same files. A 0.4.x config found with a {@code done} marker (the files
 * were put back from a backup to run 0.4.x again) is upgraded again with a new backup.
 *
 * <p>The whole upgrade, from the backup to the done marker, holds {@code config/openziti/upgrade.lock}, so two games
 * started together from one folder never write the same files at once.
 */
public final class Upgrade {

    /** The format this mod writes. */
    public static final String FORMAT = "0.5.0";
    private static final String MARKER = "upgrade.json";
    private static final String BACKUP_PREFIX = "backup-0.4.x-";
    private static final String BACKUP_DONE = "BACKUP.txt";
    private static final String LOCK = "upgrade.lock";
    /** How long a start waits for another game in the same folder to finish its upgrade. */
    private static final long LOCK_WAIT_MS = 60_000;
    /** Every key a 0.4.x config has. A config with any other key was written by 0.5.0 or later. */
    private static final Set<String> KEYS_04 = Set.of("identityPath", "serverEnabled", "serviceName");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    /** Set when this start upgraded from 0.4.x: what the player is told. */
    private static volatile String NOTICE;
    private static volatile boolean MIGRATING;
    /** From {@link #beforeConfigLoad} until {@link #endStartup}. */
    private static volatile boolean STARTUP;
    private static volatile Path BACKUP;
    private static volatile String FROM;
    /** Server entries tagged this start, or -1 when there was no servers.dat. */
    private static volatile int SERVERS_TAGGED = -1;
    /** Held from before the backup until the done marker is written. */
    private static FileChannel lockChannel;
    private static FileLock lock;

    private Upgrade() {}

    static Path configDir() {
        try {
            return net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir();
        } catch (Throwable t) {
            return Paths.get("config");
        }
    }

    static Path gameDir() {
        try {
            return net.fabricmc.loader.api.FabricLoader.getInstance().getGameDir();
        } catch (Throwable t) {
            return Paths.get("");
        }
    }

    /**
     * Before the config is loaded: decides what this install is and, for 0.4.x, backs up the originals, tags the
     * server list and writes the config in the new format. Never throws: a failed upgrade is logged and the mod
     * starts on the files as they are, which 0.5.0 still reads.
     */
    public static void beforeConfigLoad(boolean client) {
        STARTUP = true;
        try {
            lock(configDir().resolve(ZitiMc.MOD_ID));
            before(configDir(), gameDir(), client);
        } catch (Throwable t) {
            MIGRATING = false;
            ZitiMc.LOG.error("[upgrade] Could not upgrade the OpenZiti MC files to {}; starting on them as they are."
                + " Nothing was deleted. It is tried again on the next start.", FORMAT, t);
        }
        // The lock is kept through Cloth Config's registration, which saves the config, until endStartup().
    }

    /**
     * After the config is registered and any upgrade is recorded: releases the upgrade lock. From here on the config
     * is written whenever the player saves it.
     */
    public static void endStartup() {
        STARTUP = false;
        unlock();
    }

    /**
     * False while the game starts without the upgrade lock (another game in this folder held it past the wait): it
     * may be mid-upgrade, so this one must not write the config under it. Cloth Config saves on registration.
     */
    public static boolean configWritesAllowed() {
        return !STARTUP || lock != null;
    }

    /**
     * Writes the config whole, to a temp file of its own moved over the live one, as Cloth Config's Gson serializer
     * would lay it out (pretty printed). Cloth's own serializer truncates the live file and writes in place, so a game
     * killed mid-write left it empty.
     */
    public static void writeConfig(Object cfg) throws IOException {
        writeAtomically(configDir().resolve(ZitiMc.MOD_ID + ".json"),
            new GsonBuilder().setPrettyPrinting().create().toJson(cfg).getBytes(StandardCharsets.UTF_8));
    }

    /** Waits for another game in this folder to finish its upgrade, then holds the lock until {@link #unlock}. */
    static synchronized void lock(Path modDir) throws IOException {
        if (lock != null) return;
        Files.createDirectories(modDir);
        FileChannel ch = FileChannel.open(modDir.resolve(LOCK), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
        try {
            long deadline = System.currentTimeMillis() + LOCK_WAIT_MS;
            FileLock l;
            while ((l = ch.tryLock()) == null) {
                if (System.currentTimeMillis() > deadline) {
                    throw new IOException("another game started from this folder is still upgrading the OpenZiti MC"
                        + " files (" + modDir.resolve(LOCK) + " is locked)");
                }
                try {
                    Thread.sleep(100);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IOException("interrupted waiting for " + modDir.resolve(LOCK), e);
                }
            }
            lockChannel = ch;
            lock = l;
        } catch (IOException | RuntimeException e) {
            ch.close();
            throw e;
        }
    }

    static synchronized void unlock() {
        try {
            if (lock != null) lock.release();
            if (lockChannel != null) lockChannel.close();
        } catch (IOException e) {
            ZitiMc.LOG.debug("[upgrade] releasing {}: {}", LOCK, e.toString());
        } finally {
            lock = null;
            lockChannel = null;
        }
    }

    static void before(Path configDir, Path gameDir, boolean client) throws IOException {
        Path modDir = configDir.resolve(ZitiMc.MOD_ID);
        Path marker = modDir.resolve(MARKER);
        Path configFile = configDir.resolve(ZitiMc.MOD_ID + ".json");
        JsonObject recorded = readMarker(marker);
        boolean upgrading = recorded != null && "upgrading".equals(string(recorded, "state"));
        // A marker that says upgrading is an attempt that did not finish: it names the backup to recover from.
        boolean marked = recorded != null && !upgrading;
        Path earlier = null;
        if (upgrading) {
            String b = string(recorded, "backup");
            Path named = b.isEmpty() ? null : Paths.get(b);
            earlier = named != null && Files.isRegularFile(named.resolve(BACKUP_DONE)) ? named : completeBackup(modDir);
        } else if (!marked) {
            earlier = completeBackup(modDir);
        }

        JsonObject config = null;
        IOException unreadable = null;
        if (Files.isRegularFile(configFile)) {
            try {
                config = readObject(configFile);
            } catch (IOException torn) {
                unreadable = torn;
            }
        }
        Path saved = earlier == null ? null : earlier.resolve(configFile.getFileName());
        if (config == null && saved != null && Files.isRegularFile(saved)) {
            // An earlier try stopped while the config was being written: put the 0.4.x one back and go again.
            ZitiMc.LOG.warn("[upgrade] {} {}; putting back the 0.4.x copy from {}", configFile,
                unreadable == null ? "is missing" : "cannot be read (" + unreadable.getMessage() + ")",
                earlier.toAbsolutePath());
            writeAtomically(configFile, Files.readAllBytes(saved));
            config = readObject(configFile);
        } else if (unreadable != null) {
            throw unreadable;
        }
        boolean legacy = config != null && KEYS_04.containsAll(config.keySet());

        if (!legacy && marked) {
            if (client && "pending".equals(string(recorded, "serversDat"))) {
                finishPendingServerList(marker, recorded, gameDir.resolve("servers.dat"));
            }
            ZitiMc.LOG.info("[upgrade] Files already in the {} format ({}); nothing to upgrade", FORMAT, marker);
            return;
        }
        if (!legacy && earlier == null) {
            FROM = config == null ? "new install" : "0.5.0";
            writeMarker(marker, FROM, null, true);
            ZitiMc.LOG.info("[upgrade] {}: nothing to upgrade; wrote {}",
                config == null ? "New install" : "config/openziti.json is already in the 0.5.0 format", marker);
            return;
        }

        FROM = "0.4.x";
        Path serversDat = client ? gameDir.resolve("servers.dat") : null;
        if (!legacy) {
            // A 0.5.0 config beside a complete backup and no marker: an earlier try wrote the config and stopped.
            BACKUP = earlier;
            ZitiMc.LOG.info("[upgrade] Finishing an upgrade from 0.4.x that did not complete; the originals are in {}",
                earlier.toAbsolutePath());
        } else if (earlier != null && sameBytes(earlier.resolve(configFile.getFileName()), configFile)) {
            BACKUP = earlier;
            ZitiMc.LOG.info("[upgrade] Finishing an upgrade from 0.4.x that did not complete; the originals are in {}",
                earlier.toAbsolutePath());
        } else {
            if (marked) {
                ZitiMc.LOG.info("[upgrade] {} is in the 0.4.x format again (put back from a backup?); upgrading it"
                    + " again, with a new backup", configFile);
            }
            BACKUP = backup(modDir, configFile, identityFile(config), serversDat);
        }
        // Recorded before any live file changes, so a start after a crash finds this attempt's backup even when an
        // earlier upgrade's done marker was here.
        writeMarker(marker, FROM, BACKUP, false);
        // servers.dat before the config: if this fails, the config still says 0.4.x and the next start tries again.
        SERVERS_TAGGED = serversDat != null && Files.isRegularFile(serversDat)
            ? ServerListFile.tagOpenZitiEntries(serversDat) : -1;
        if (SERVERS_TAGGED >= 0) {
            ZitiMc.LOG.info("[upgrade] Tagged {} server-list entr{} from 0.4.x as OpenZiti", SERVERS_TAGGED,
                SERVERS_TAGGED == 1 ? "y" : "ies");
        }
        if (legacy) {
            // Written whole before Cloth Config opens the file, so the 0.5.0 shape is on disk even if a later save
            // is cut short; such a file is put back from the backup on the next start (above).
            JsonObject upgraded = config.deepCopy();
            applyTo(upgraded);
            writeAtomically(configFile, GSON.toJson(upgraded).getBytes(StandardCharsets.UTF_8));
        }
        MIGRATING = true;
    }

    private static void applyTo(JsonObject config) {
        boolean serverEnabled = config.has("serverEnabled") && config.get("serverEnabled").isJsonPrimitive()
            && config.get("serverEnabled").getAsBoolean();
        config.addProperty("lanNetwork", serverEnabled ? "openziti" : "internet");
        config.addProperty("zrok2Mode", false);
    }

    /**
     * After the config is loaded: sets what 0.4.x meant and lets the caller save the config in the new format, then
     * writes the marker. Answers true when the config must be saved.
     */
    public static boolean applyToConfig(ZitiMcConfig cfg) {
        if (!MIGRATING) return false;
        // 0.4.x hosted every LAN world on OpenZiti when serverEnabled was on; keep that the screen's first choice.
        cfg.lanNetwork = cfg.serverEnabled ? "openziti" : "internet";
        // 0.4.x had no zrok: its dotless server names are OpenZiti services.
        cfg.zrok2Mode = false;
        // A 0.4.x dedicated server hosted on OpenZiti; say so rather than leave it to follow zrok2Mode.
        cfg.serverNetwork = "openziti";
        ZitiMc.LOG.info("[upgrade] 0.4.x config: identityPath={}, serverEnabled={}, serviceName={} kept;"
            + " lanNetwork={}, serverNetwork=openziti, zrok2Mode=false", cfg.identityPath, cfg.serverEnabled,
            cfg.serviceName, cfg.lanNetwork);
        return true;
    }

    /**
     * After the upgraded config is saved: records the upgrade and builds the line the player is shown. {@code saved}
     * false (the final save failed) leaves the marker at upgrading, so the next start finishes the upgrade.
     */
    public static void afterConfigSaved(ZitiMcConfig cfg, boolean saved) {
        if (!MIGRATING) return;
        try {
            // The preliminary rewrite already put lanNetwork on disk, so only the final save's own answer counts.
            if (!saved) throw new IOException("the upgraded config/openziti.json could not be saved");
            Path configFile = configDir().resolve(ZitiMc.MOD_ID + ".json");
            if (!Files.isRegularFile(configFile) || !readObject(configFile).has("lanNetwork")) {
                throw new IOException(configFile + " was not saved in the " + FORMAT + " format");
            }
            Path marker = configDir().resolve(ZitiMc.MOD_ID).resolve(MARKER);
            writeMarker(marker, FROM, BACKUP, true);
            List<String> what = new ArrayList<>();
            what.add("settings");
            if (Files.isRegularFile(Paths.get(cfg.identityPath))) what.add("identity " + Paths.get(cfg.identityPath).getFileName());
            if (SERVERS_TAGGED >= 0) what.add("server list");
            NOTICE = "OpenZiti MC upgraded your 0.4.x " + String.join(", ", what) + " to " + FORMAT
                + ". The originals are backed up in " + gameDir().toAbsolutePath().normalize()
                    .relativize(BACKUP.toAbsolutePath().normalize()).toString().replace('\\', '/');
            ZitiMc.LOG.info("[upgrade] Done: {}", NOTICE);
        } catch (Throwable t) {
            ZitiMc.LOG.error("[upgrade] Could not write the upgrade marker; the upgrade runs again next start", t);
        } finally {
            MIGRATING = false;
        }
    }

    /**
     * Saves the upgraded config whole, beside the file and moved over it: Cloth Config's own save truncates the file
     * and writes it in place. Same output as Cloth's serializer (Gson, pretty printed). Answers false, after logging,
     * when it failed; {@link #afterConfigSaved} then does not mark the upgrade done.
     */
    public static boolean saveConfig(ZitiMcConfig cfg) {
        try {
            writeConfig(cfg);
            return true;
        } catch (Throwable t) {
            ZitiMc.LOG.error("[upgrade] Could not save the upgraded config/openziti.json", t);
            return false;
        }
    }

    /**
     * An install upgraded by an early 0.5.0 build recorded {@code serversDat: "pending"} and tagged the server list
     * later, when Multiplayer was opened. That hook is gone: tag the list now, and record it done only after the file
     * is replaced.
     */
    private static void finishPendingServerList(Path marker, JsonObject recorded, Path serversDat) {
        try {
            int tagged = Files.isRegularFile(serversDat) ? ServerListFile.tagOpenZitiEntries(serversDat) : 0;
            ZitiMc.LOG.info("[upgrade] Tagged {} server-list entr{} from 0.4.x as OpenZiti (left pending by an"
                + " earlier upgrade)", tagged, tagged == 1 ? "y" : "ies");
            JsonObject m = recorded.deepCopy();
            m.addProperty("serversDat", "done");
            m.addProperty("serversTagged", tagged);
            writeAtomically(marker, GSON.toJson(m).getBytes(StandardCharsets.UTF_8));
        } catch (Throwable t) {
            ZitiMc.LOG.warn("[upgrade] Could not tag the server list left pending by an earlier upgrade; tried again"
                + " next start: {}", t.toString());
        }
    }

    /** The line to show the player once, or null. */
    public static String takeNotice() {
        String n = NOTICE;
        NOTICE = null;
        return n;
    }

    /** Short line for a toast: where the backup is. Null when there was no upgrade this start. */
    public static String toastLine() {
        Path b = BACKUP;
        return NOTICE == null || b == null ? null : "Backup: config/" + ZitiMc.MOD_ID + "/" + b.getFileName();
    }

    // -- files ----------------------------------------------------------------------------

    private static Path identityFile(JsonObject config) {
        String p = "config/openziti/identity.json";
        if (config != null && config.has("identityPath") && config.get("identityPath").isJsonPrimitive()) {
            p = config.get("identityPath").getAsString();
        }
        if (p == null || p.isBlank()) return null;
        try {
            return Paths.get(p);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** Copies the originals into a new backup folder. The originals are only read. */
    static Path backup(Path modDir, Path configFile, Path identity, Path serversDat) throws IOException {
        String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
        Path done = modDir.resolve(BACKUP_PREFIX + stamp);
        for (int i = 2; Files.exists(done); i++) done = modDir.resolve(BACKUP_PREFIX + stamp + "-" + i);
        Path partial = modDir.resolve(".partial-" + done.getFileName());
        if (Files.exists(partial)) deleteTree(partial);
        Files.createDirectories(partial);
        StringBuilder manifest = new StringBuilder()
            .append("OpenZiti MC: copies of the 0.4.x files, made before the upgrade to ").append(FORMAT).append(".\n")
            .append("The originals were not moved. To go back to 0.4.x, copy these over them.\n\n");
        copy(configFile, partial.resolve(configFile.getFileName()), configFile.getFileName().toString(), manifest);
        if (identity != null) copy(identity, partial.resolve("identity").resolve(identity.getFileName()), "identity/" + identity.getFileName(), manifest);
        if (serversDat != null) copy(serversDat, partial.resolve("servers.dat"), "servers.dat", manifest);
        Files.writeString(partial.resolve(BACKUP_DONE), manifest.toString(), StandardCharsets.UTF_8);
        move(partial, done);
        ZitiMc.LOG.info("[upgrade] Backed up the 0.4.x files to {}:\n{}", done.toAbsolutePath(), manifest.toString().trim());
        return done;
    }

    private static void copy(Path from, Path to, String label, StringBuilder manifest) throws IOException {
        if (!Files.isRegularFile(from)) return;
        // The identity holds a private key: every copy is owner-only, whatever the folder passes down, and its
        // attributes are not copied (a file readable by others in a private folder would be readable here).
        PrivateFiles.write(to, Files.readAllBytes(from));
        manifest.append(from.toAbsolutePath().normalize()).append("\n  copied to ").append(label).append('\n');
    }

    /** The newest backup folder that was completed, or null. */
    static Path completeBackup(Path modDir) throws IOException {
        if (!Files.isDirectory(modDir)) return null;
        Path best = null;
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(modDir, BACKUP_PREFIX + "*")) {
            for (Path p : ds) {
                if (!Files.isRegularFile(p.resolve(BACKUP_DONE))) continue;
                if (best == null || p.getFileName().toString().compareTo(best.getFileName().toString()) > 0) best = p;
            }
        }
        return best;
    }

    private static boolean sameBytes(Path a, Path b) throws IOException {
        return Files.isRegularFile(a) && Files.isRegularFile(b) && Arrays.equals(Files.readAllBytes(a), Files.readAllBytes(b));
    }

    private static void writeMarker(Path marker, String from, Path backup, boolean done) throws IOException {
        JsonObject m = new JsonObject();
        m.addProperty("format", FORMAT);
        m.addProperty("state", done ? "done" : "upgrading");
        m.addProperty("from", from);
        m.addProperty("at", LocalDateTime.now().toString());
        if (backup != null) m.addProperty("backup", backup.toAbsolutePath().normalize().toString());
        if (done) {
            m.addProperty("serversDat", SERVERS_TAGGED < 0 ? "none" : "done");
            if (SERVERS_TAGGED >= 0) m.addProperty("serversTagged", SERVERS_TAGGED);
        }
        Files.createDirectories(marker.getParent());
        writeAtomically(marker, GSON.toJson(m).getBytes(StandardCharsets.UTF_8));
    }

    /** The marker, or null when there is none or it cannot be read (then the backups decide, as with none). */
    private static JsonObject readMarker(Path marker) {
        if (!Files.isRegularFile(marker)) return null;
        try {
            return readObject(marker);
        } catch (IOException e) {
            ZitiMc.LOG.warn("[upgrade] Ignoring unreadable {}: {}", marker, e.getMessage());
            return null;
        }
    }

    private static String string(JsonObject o, String key) {
        JsonElement e = o == null ? null : o.get(key);
        return e != null && e.isJsonPrimitive() ? e.getAsString() : "";
    }

    private static JsonObject readObject(Path p) throws IOException {
        String text = Files.readString(p, StandardCharsets.UTF_8);
        JsonElement e;
        try {
            e = JsonParser.parseString(text);
        } catch (RuntimeException bad) {
            throw new IOException("Cannot read " + p + ": " + bad.getMessage(), bad);
        }
        if (e == null || !e.isJsonObject()) throw new IOException("Cannot read " + p + ": not a JSON object");
        return e.getAsJsonObject();
    }

    /** Writes a temp file of its own beside {@code target} and moves it over, so two writers never share one. */
    static void writeAtomically(Path target, byte[] bytes) throws IOException {
        Path dir = target.toAbsolutePath().getParent();
        Files.createDirectories(dir);
        Path tmp = Files.createTempFile(dir, target.getFileName() + ".", ".tmp");
        try {
            Files.write(tmp, bytes);
            try {
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    private static void move(Path from, Path to) throws IOException {
        try {
            Files.move(from, to, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(from, to);
        }
    }

    private static void deleteTree(Path dir) throws IOException {
        try (var walk = Files.walk(dir)) {
            for (Path p : walk.sorted(java.util.Comparator.reverseOrder()).toList()) Files.deleteIfExists(p);
        }
    }
}
