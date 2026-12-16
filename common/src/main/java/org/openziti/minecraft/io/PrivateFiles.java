package org.openziti.minecraft.io;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.EnumSet;
import java.util.List;

/** Writes files that hold secrets: private keys of identities, and account tokens. */
public final class PrivateFiles {

    private PrivateFiles() {}

    /**
     * Writes {@code content} to a new temporary file that only the owner can read from the
     * moment it holds anything, then moves it into place. POSIX gets mode 600 at creation;
     * Windows gets an ACL with the owner alone, replacing what the folder would pass down,
     * since a custom folder can grant other users read.
     */
    public static void write(Path path, String content) throws IOException {
        write(path, content.getBytes(StandardCharsets.UTF_8));
    }

    /** As {@link #write(Path, String)}, for bytes copied as they are (a backup of a secret file). */
    public static void write(Path path, byte[] content) throws IOException {
        AtomicFiles.write(path, content, true);
    }

    /**
     * Fails now if a secret could not be written to {@code dir} limited to its owner. Run before
     * anything that hands out a secret once (zrok2 /enable, a single-use enrollment token), so a
     * refused save is found before the credential is spent.
     */
    public static void checkCanWrite(Path dir) throws IOException {
        Path abs = dir.toAbsolutePath();
        Files.createDirectories(abs);
        boolean posix = AtomicFiles.POSIX;
        Path probe = posix
            ? Files.createTempFile(abs, ".ozmc-", ".probe",
                PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")))
            : Files.createTempFile(abs, ".ozmc-", ".probe");
        try {
            if (!posix) AtomicFiles.ownerOnly(probe);
        } finally {
            Files.deleteIfExists(probe);
        }
    }

    /**
     * Creates {@code path} empty and owner-only, failing with {@link FileAlreadyExistsException}
     * if it exists, or if the file system refuses the name. Creation is atomic, so two callers never
     * both get the same path. {@link #write} later replaces it. Run before spending a single-use credential.
     */
    public static void reserve(Path path) throws IOException {
        Path abs = path.toAbsolutePath();
        Files.createDirectories(abs.getParent());
        if (AtomicFiles.POSIX) {
            Files.createFile(abs, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
            return;
        }
        Files.createFile(abs);
        try {
            AtomicFiles.ownerOnly(abs);
        } catch (IOException e) {
            Files.deleteIfExists(abs);
            throw e;
        }
    }

    /** Limits an existing folder to its owner: mode 700, or an ACL with the owner alone. */
    public static void ownerOnlyDir(Path dir) throws IOException {
        limit(dir, "rwx------");
    }

    /** Limits an existing file to its owner: mode 600, or an ACL with the owner alone. */
    public static void ownerOnlyFile(Path file) throws IOException {
        limit(file, "rw-------");
    }

    private static void limit(Path path, String mode) throws IOException {
        if (Files.isSymbolicLink(path)) throw new IOException(path + " is a link; not trusting it");
        if (AtomicFiles.POSIX) {
            try {
                Files.setPosixFilePermissions(path, PosixFilePermissions.fromString(mode));
            } catch (UnsupportedOperationException e) {
                throw new IOException("cannot limit " + path + " to its owner: " + e, e);
            }
        } else {
            AtomicFiles.ownerOnly(path);
        }
    }
}
