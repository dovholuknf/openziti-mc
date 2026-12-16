package org.openziti.minecraft.identity;

import org.openziti.minecraft.ModLog;
import org.openziti.minecraft.io.PrivateFiles;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/** A {@code .jwt} is a one-time enrollment token: this enrolls it and saves the identity as a {@code .json}. */
public final class JwtEnrollment {
    private JwtEnrollment() {}

    public static boolean isJwt(Path p) {
        return p != null && p.getFileName() != null
            && p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".jwt");
    }

    /** The {@code .json} this mod saves when it enrolls {@code jwt}. May not exist. */
    public static Path savedFor(Path jwt) {
        return IdentityFiles.dir().resolve(jsonName(base(jwt), ""));
    }

    private static String base(Path jwt) {
        String name = jwt.getFileName().toString();
        return name.substring(0, name.length() - ".jwt".length());
    }

    /** Most file systems allow 255 bytes in a name; a .jwt that long has no room for ".json". */
    private static final int MAX_NAME_BYTES = 255;

    /** {@code base + suffix + ".json"}, with {@code base} cut short to fit {@link #MAX_NAME_BYTES}. */
    private static String jsonName(String base, String suffix) {
        String tail = suffix + ".json";
        int room = MAX_NAME_BYTES - tail.getBytes(StandardCharsets.UTF_8).length;
        while (base.getBytes(StandardCharsets.UTF_8).length > room) {
            base = base.substring(0, base.offsetByCodePoints(base.length(), -1));
        }
        return base + tail;
    }

    /**
     * Enrolls {@code jwt} and saves the identity. Returns the new {@code .json}. Fails with a
     * message that says a used token cannot be enrolled again, and names the {@code .json}
     * this mod saved from it before, if there is one.
     */
    public static Path enroll(Path jwt) throws IOException {
        if (!Files.isRegularFile(jwt)) throw new IOException("Identity file not found: " + jwt);
        Path out = reserveOutput(jwt);
        String id;
        try {
            id = ZitiEnroll.enroll(Files.readString(jwt, StandardCharsets.UTF_8).trim());
        } catch (EnrollException | IOException | RuntimeException t) {
            release(out);
            Path before = savedFor(jwt);
            String hint = Files.isRegularFile(before) && before.toFile().length() > 0
                ? " If this .jwt was enrolled before, choose " + before.toAbsolutePath() + " instead."
                : " A .jwt works only once: if it was used already, ask for a new one or choose the .json"
                    + " made from it.";
            // The SDK's token parser quotes the file in its messages, so neither they nor the
            // cause reach the log or the player: the exception's class only, and fixed words.
            ModLog.LOG.warn("Enrolling {} failed ({})", jwt, t.getClass().getName());
            throw new IOException("Could not enroll " + jwt.getFileName() + ": " + reason(t) + "." + hint);
        }
        // The identity holds its private key.
        try {
            PrivateFiles.write(out, id);
        } catch (IOException | RuntimeException e) {
            release(out);
            throw e;
        }
        ModLog.LOG.info("Enrolled {} and saved the identity to {}", jwt, out.toAbsolutePath());
        return out;
    }

    /**
     * Claims the {@code .json} this enrollment writes: {@link #savedFor} or, when that exists,
     * the first free {@code -2}, {@code -3}, ... An identity this mod made before is kept.
     * Each name is created empty and owner-only in one step, so two enrollments of tokens with
     * the same name never get the same file, and the one that finishes last cannot replace the
     * other's identity.
     */
    private static Path reserveOutput(Path jwt) throws IOException {
        Path out = savedFor(jwt);
        for (int i = 2; ; i++) {
            try {
                PrivateFiles.reserve(out);
                return out;
            } catch (FileAlreadyExistsException e) {
                out = IdentityFiles.dir().resolve(jsonName(base(jwt), "-" + i));
            }
        }
    }

    /** Gives back a claimed name whose enrollment failed. */
    private static void release(Path out) {
        try {
            Files.deleteIfExists(out);
        } catch (IOException e) {
            ModLog.LOG.warn("Could not remove the empty {}", out, e);
        }
    }

    /** Fixed words for why enrollment failed; never the exception's message, which can quote the token. */
    private static String reason(Throwable t) {
        for (Throwable c = t; c != null; c = c.getCause()) {
            if (c instanceof java.net.ConnectException || c instanceof java.net.UnknownHostException
                    || c instanceof java.net.SocketTimeoutException || c instanceof java.net.http.HttpTimeoutException) {
                return "the controller could not be reached";
            }
            if (c instanceof javax.net.ssl.SSLException) return "the controller's TLS connection failed";
            if (c == c.getCause()) break;
        }
        return "the token is not valid, or the controller refused it";
    }
}
