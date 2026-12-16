package org.openziti.minecraft.io;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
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

/** The one way the mod replaces a file: a temp file of its own beside the target, then a move. */
public final class AtomicFiles {

    static final boolean POSIX = FileSystems.getDefault().supportedFileAttributeViews().contains("posix");

    private AtomicFiles() {}

    /**
     * Writes {@code bytes} to a new temp file beside {@code target} and moves it over, so two writers never share
     * one and a reader never sees half a file. With {@code ownerOnly} the temp file is limited to its owner before
     * it holds anything (mode 600, or on Windows an ACL with the owner alone, replacing what the folder would pass
     * down); a file that cannot be limited is never written.
     */
    public static void write(Path target, byte[] bytes, boolean ownerOnly) throws IOException {
        Path dir = target.toAbsolutePath().getParent();
        Files.createDirectories(dir);
        String prefix = ownerOnly ? ".ozmc-" : target.getFileName() + ".";
        Path tmp = ownerOnly && POSIX
            ? Files.createTempFile(dir, prefix, ".tmp",
                PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")))
            : Files.createTempFile(dir, prefix, ".tmp");
        try {
            if (ownerOnly && !POSIX) ownerOnly(tmp);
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

    /** Limits an existing file to its owner with an ACL (the non-POSIX case). */
    static void ownerOnly(Path file) throws IOException {
        AclFileAttributeView view = Files.getFileAttributeView(file, AclFileAttributeView.class);
        if (view == null) {
            throw new IOException("cannot limit " + file + " to its owner (no POSIX permissions or ACLs here);"
                + " not writing a secret to it");
        }
        try {
            AclEntry owner = AclEntry.newBuilder()
                .setType(AclEntryType.ALLOW)
                .setPrincipal(view.getOwner())
                .setPermissions(EnumSet.allOf(AclEntryPermission.class))
                .build();
            view.setAcl(List.of(owner));
        } catch (RuntimeException e) {
            throw new IOException("cannot limit " + file + " to its owner; not writing a secret to it: " + e, e);
        }
    }
}
