package org.openziti.minecraft.net;

import com.goterl.lazysodium.LazySodium;
import com.goterl.lazysodium.LazySodiumJava;
import com.goterl.lazysodium.SodiumJava;
import com.goterl.lazysodium.utils.LibraryLoader;
import org.openziti.crypto.CryptoLoader;
import org.openziti.minecraft.identity.PrivateFiles;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.concurrent.TimeUnit;

/**
 * Loads libsodium for the SDK (found by {@code ServiceLoader} through
 * META-INF/services/org.openziti.crypto.CryptoLoader) from a copy kept in the player's own cache.
 *
 * <p>The SDK's own loader (lazysodium's ResourceLoader) unzips this whole mod jar, about 17,600
 * files and 64 MB, into a new temp folder on every launch to reach one 0.5 MB library, then
 * deletes only the library and leaves the rest. That took 11 to 23 s a launch, and antivirus
 * scans every new file. This copies the library once to {@code openziti-mc/native/<sha-256 prefix>/}
 * in the player's cache folder ({@code %LOCALAPPDATA%} on Windows, {@code ~/Library/Caches} on
 * macOS, {@code $XDG_CACHE_HOME} or {@code ~/.cache} elsewhere), so a new library (another mod
 * version) gets a folder of its own, and later launches load it from there after checking its hash.
 *
 * <p>The cache is outside the game folder, which may be shared with other accounts. The folder
 * and the file are limited to the player before the hash is checked, so no other account can
 * swap the file between the check and the load. On Linux and macOS every folder above it, after
 * symbolic links are resolved, must also be owned by the player or root and not writable by
 * others unless sticky (like {@code /tmp}); otherwise another account could rename one and put
 * its own library at the checked path. On Windows the folders above it are not checked: the
 * profile's own access list commonly lets other accounts in, and those accounts can already write
 * the player's {@code .minecraft} and its mods. Where any of this fails, or the copy there will not load (a cache on a
 * {@code noexec} mount), the library goes to a new private temp folder for this launch, held to
 * the same checks, and is loaded from there; that folder is deleted when the game exits (on
 * Windows the loaded library cannot be, and stays). Nothing else in the temp folder is touched:
 * another game may be loading its own copy.
 * If neither place works, the library is not loaded. The SDK's own loader is never used: it
 * unpacks through the JVM's temp path, which the mod has not checked.
 *
 * <p>{@link #preload()} loads it ahead of time without touching the SDK's {@code Crypto} class:
 * a failed load there would leave {@code Crypto} unusable until restart. {@link #load()} then
 * hands the SDK the instance already loaded.
 */
public final class CachedSodiumLoader implements CryptoLoader {

    private static final Logger LOG = LoggerFactory.getLogger("ziti-minecraft");

    /** Temp folders made when the cache could not be used. */
    private static final String TEMP_PREFIX = "openziti-sodium-";

    /** The library once loaded; the SDK and the warm-up share it. */
    private static LazySodium loaded;

    @Override
    public LazySodium load() {
        try {
            return preload();
        } catch (Throwable t) {
            // No fallback to the SDK's loader: it unpacks through a temp path the mod has not checked.
            LOG.error("libsodium: could not load it from a folder another account cannot change ({}); OpenZiti and"
                + " zrok are unavailable", t.toString());
            throw new IllegalStateException("libsodium not loaded: " + t.getMessage(), t);
        }
    }

    /** Loads the library now, or answers the copy already loaded. Throws if it cannot be loaded. */
    public static synchronized LazySodium preload() throws IOException, NoSuchAlgorithmException {
        if (loaded != null) return loaded;
        long t0 = System.nanoTime();
        String resource = LibraryLoader.getSodiumPathInResources();
        byte[] bytes;
        try (InputStream in = CachedSodiumLoader.class.getClassLoader().getResourceAsStream(resource)) {
            if (in == null) throw new IOException("no " + resource + " in the mod jar");
            bytes = in.readAllBytes();
        }
        byte[] hash = sha256(bytes);
        String name = resource.substring(resource.lastIndexOf('/') + 1);
        Path dir = null;
        Path lib;
        LazySodium sodium;
        try {
            // The load is part of the cache attempt: a cache on a noexec mount verifies fine and then will not load.
            dir = cacheRoot().resolve(HexFormat.of().formatHex(hash, 0, 8));
            lib = cachedLibrary(dir, name, bytes, hash);
            sodium = new LazySodiumJava(new SodiumJava(lib.toString()));
        } catch (IOException | RuntimeException | LinkageError e) {
            LOG.warn("libsodium: cannot load a private copy from {} ({}); using a temp copy for this launch",
                dir, e.toString());
            lib = tempLibrary(name, bytes);
            sodium = new LazySodiumJava(new SodiumJava(lib.toString()));
        }
        loaded = sodium;
        LOG.info("libsodium: {} loaded in {} ms", lib, ms(System.nanoTime() - t0));
        return loaded;
    }

    /** A copy in a new private temp folder for this launch, every link resolved and held to the cache's checks. */
    private static Path tempLibrary(String name, byte[] bytes) throws IOException {
        Path tmp = Files.createTempDirectory(TEMP_PREFIX);
        tmp.toFile().deleteOnExit();
        PrivateFiles.ownerOnlyDir(tmp);
        // Every link resolved, and held to the same checks as the cache.
        tmp = tmp.toRealPath();
        checkPath(tmp);
        Path lib = tmp.resolve(name);
        // Registered after the folder's, so it is deleted first. Windows keeps a loaded library open, so there it
        // stays: one 0.5 MB file, not the 64 MB the SDK's loader leaves.
        lib.toFile().deleteOnExit();
        PrivateFiles.write(lib, bytes);
        return lib;
    }

    private static boolean windows() {
        return System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).startsWith("windows");
    }

    /** {@code openziti-mc/native} in the player's own cache folder. */
    private static Path cacheRoot() throws IOException {
        String os = System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT);
        String home = System.getProperty("user.home", "");
        Path base;
        if (windows()) {
            String local = System.getenv("LOCALAPPDATA");
            base = local != null && !local.isBlank() ? Paths.get(local) : Paths.get(home, "AppData", "Local");
        } else if (os.contains("mac")) {
            base = Paths.get(home, "Library", "Caches");
        } else {
            String xdg = System.getenv("XDG_CACHE_HOME");
            base = xdg != null && !xdg.isBlank() && Paths.get(xdg).isAbsolute() ? Paths.get(xdg) : Paths.get(home, ".cache");
        }
        if (!base.isAbsolute()) throw new IOException("no absolute cache folder (user.home is '" + home + "')");
        return base.resolve("openziti-mc").resolve("native").normalize();
    }

    /**
     * The copy in {@code dir}, limited to the player and then checked against {@code hash}, or a
     * new copy written there. Throws if the folder or file cannot be limited to the player, or a
     * folder above it could be changed by another account.
     */
    private static Path cachedLibrary(Path dir, String name, byte[] bytes, byte[] hash)
            throws IOException, NoSuchAlgorithmException {
        Files.createDirectories(dir);
        // Every link resolved: the path checked is the path loaded.
        dir = dir.toRealPath();
        // The openziti-mc and native folders too: an account that could rename in them could swap the hash folder.
        PrivateFiles.ownerOnlyDir(dir.getParent().getParent());
        PrivateFiles.ownerOnlyDir(dir.getParent());
        PrivateFiles.ownerOnlyDir(dir);
        checkPath(dir);
        Path lib = dir.resolve(name);
        if (Files.isRegularFile(lib, LinkOption.NOFOLLOW_LINKS)) {
            PrivateFiles.ownerOnlyFile(lib);
            if (MessageDigest.isEqual(hash, sha256(Files.readAllBytes(lib)))) return lib;
        }
        PrivateFiles.write(lib, bytes);
        LOG.info("libsodium: copied it out of the mod jar to {}", lib);
        return lib;
    }

    /**
     * Throws unless {@code dir} and every folder above it is owned by the player (the owner of
     * {@code dir}, which this mod made) or root, and is not writable by group or others unless sticky.
     */
    private static void checkAncestors(Path dir) throws IOException {
        int me = (Integer) Files.getAttribute(dir, "unix:uid", LinkOption.NOFOLLOW_LINKS);
        for (Path p = dir; p != null; p = p.getParent()) {
            int uid = (Integer) Files.getAttribute(p, "unix:uid", LinkOption.NOFOLLOW_LINKS);
            int mode = (Integer) Files.getAttribute(p, "unix:mode", LinkOption.NOFOLLOW_LINKS);
            if (uid != me && uid != 0) {
                throw new IOException(p + " belongs to another account");
            }
            if ((mode & 0022) != 0 && (mode & 01000) == 0) {
                throw new IOException(p + " can be changed by other accounts");
            }
        }
    }

    /**
     * Linux and macOS: throws unless no other account can rename {@code dir} or a folder above it. Windows: not
     * checked (see the class comment).
     */
    private static void checkPath(Path dir) throws IOException {
        if (!windows()) checkAncestors(dir);
    }

    private static byte[] sha256(byte[] bytes) throws NoSuchAlgorithmException {
        return MessageDigest.getInstance("SHA-256").digest(bytes);
    }

    private static long ms(long nanos) {
        return TimeUnit.NANOSECONDS.toMillis(nanos);
    }
}
