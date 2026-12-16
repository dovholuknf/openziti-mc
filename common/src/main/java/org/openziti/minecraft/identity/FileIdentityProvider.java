package org.openziti.minecraft.identity;

import org.openziti.minecraft.ModLog;
import org.openziti.Ziti;
import org.openziti.ZitiContext;
import org.openziti.minecraft.ZitiMc;

import java.io.IOException;
import java.security.KeyStore;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Loads an already-enrolled {@code .json} identity via
 * {@link Ziti#newContext(java.io.File, char[])}. A {@code .jwt} is enrolled by
 * {@link IdentityFiles#enroll} first.
 */
public final class FileIdentityProvider implements IdentityProvider {

    private final Path path;
    private volatile ZitiContext cached;

    public FileIdentityProvider(Path path) {
        this.path = path;
    }

    @Override
    public ZitiContext load() throws IOException {
        ZitiContext ctx = cached;
        if (ctx != null) return ctx;
        synchronized (this) {
            if (cached != null) return cached;
            if (!Files.exists(path)) {
                throw new Refused("Ziti identity file not found: " + path
                    + " (set 'identityPath' in config/" + ZitiMc.MOD_ID + ".json)");
            }
            String name = path.getFileName().toString().toLowerCase();
            if (name.endsWith(".jwt")) {
                // ZitiMc enrolls a .jwt before it gets here.
                throw new Refused(path + " is an enrollment token, not an identity; enroll it first");
            }
            // The mod reads the file once and builds the key store; the SDK never parses the file,
            // because its parser quotes a malformed file, key and all, in the log.
            IdentityFiles.Checked c = IdentityFiles.check(path);
            if (c.problem() != null) throw new Refused(c.problem(), c.notAnIdentity());
            ModLog.LOG.info("Loading Ziti identity from {}", path);
            cached = newContext(c.keystore());
            return cached;
        }
    }

    /**
     * Held while adding a context to the SDK or removing one: the SDK keeps its contexts in a
     * list it changes without locking, so a removal racing a new context could lose it, and
     * {@link #newContext} can tell which one it added.
     */
    public static final Object SDK_LOCK = new Object();

    /**
     * Starts a context for the one identity in {@code ks}. {@link Ziti#init} is the key store
     * entry point both SDK bands have; it answers every context, so the new one is the one
     * that was not there before.
     */
    private static ZitiContext newContext(KeyStore ks) throws IOException {
        synchronized (SDK_LOCK) {
            Set<ZitiContext> before = Collections.newSetFromMap(new IdentityHashMap<>());
            before.addAll(Ziti.getContexts());
            List<ZitiContext> added = new ArrayList<>();
            for (ZitiContext ctx : Ziti.init(ks, false)) {
                if (!before.contains(ctx)) added.add(ctx);
            }
            if (added.size() != 1) {
                for (ZitiContext ctx : added) Ziti.removeContext(ctx);
                throw new Refused(IdentityFiles.NOT_AN_IDENTITY, true);
            }
            return added.get(0);
        }
    }

    /** The file failed the mod's own check; the message is for the player and holds none of the file. */
    public static final class Refused extends IOException {
        private final boolean notAnIdentity;

        public Refused(String message) {
            this(message, false);
        }

        /** {@code notAnIdentity}: the file is not an enrolled identity, which the screens word in the mod's own line. */
        public Refused(String message, boolean notAnIdentity) {
            super(message);
            this.notAnIdentity = notAnIdentity;
        }

        public boolean notAnIdentity() {
            return notAnIdentity;
        }
    }

    @Override
    public synchronized void invalidate() {
        cached = null;
    }
}
