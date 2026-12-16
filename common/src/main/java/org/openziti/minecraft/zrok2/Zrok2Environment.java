package org.openziti.minecraft.zrok2;

import org.openziti.minecraft.ModLog;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.openziti.minecraft.io.PrivateFiles;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * A zrok2 environment on disk, in the same layout the {@code zrok2} CLI uses
 * ({@code ~/.zrok2} by default):
 *
 * <pre>
 * metadata.json                 {"v":"v0.4"}
 * environment.json              {"zrok_token", "ziti_identity", "api_endpoint"}
 * config.json                   {"api_endpoint"}, written by {@code zrok2 config set apiEndpoint}
 * identities/environment.json   the enrolled OpenZiti identity for this environment
 * </pre>
 *
 * <p>Reading the CLI's layout means a machine that already ran {@code zrok2 enable} works
 * with no extra setup. Writing it (see {@link #save}) means an environment the mod
 * enabled is also usable by the CLI later.
 */
public record Zrok2Environment(Path root, String accountToken, String envZId, String apiEndpoint) {

    static final String METADATA_VERSION = "v0.4";

    /** The CLI's built-in API endpoint. */
    public static final String DEFAULT_API_ENDPOINT = "https://api-v2.zrok.io";

    public static Path resolveRoot(String configuredRoot) {
        if (configuredRoot != null && !configuredRoot.isBlank()) {
            return Paths.get(configuredRoot);
        }
        return Paths.get(System.getProperty("user.home"), ".zrok2");
    }

    /**
     * The API to enable a new environment against, like the CLI picks it: the mod's own
     * setting, then {@code ZROK2_API_ENDPOINT}, then {@code api_endpoint} in
     * {@code <root>/config.json}, then {@link #DEFAULT_API_ENDPOINT}. A mod setting that is
     * blank or equal to the default counts as not set. An enabled environment always uses the
     * endpoint saved in it.
     */
    public static String resolveApiEndpoint(String configured, Path root) {
        if (configured != null && !configured.isBlank() && !configured.trim().equals(DEFAULT_API_ENDPOINT)) {
            return configured.trim();
        }
        String env = System.getenv("ZROK2_API_ENDPOINT");
        if (env != null && !env.isBlank()) {
            return env.trim();
        }
        Path cfg = root.resolve("config.json");
        if (Files.isRegularFile(cfg)) {
            try {
                String api = string(JsonParser.parseString(Files.readString(cfg, StandardCharsets.UTF_8))
                    .getAsJsonObject(), "api_endpoint");
                if (!api.isBlank()) return api.trim();
            } catch (IOException | RuntimeException e) {
                org.openziti.minecraft.ModLog.LOG.warn("Ignoring unreadable {}: {}", cfg, e.getMessage());
            }
        }
        return DEFAULT_API_ENDPOINT;
    }

    /** Renames a leftover environment.json to environment.json.stale-<millis>, if there is one. */
    static void setAsideStale(Path root) throws IOException {
        Path envFile = root.resolve("environment.json");
        if (!Files.exists(envFile, java.nio.file.LinkOption.NOFOLLOW_LINKS)) return;
        Path aside = root.resolve("environment.json.stale-" + System.currentTimeMillis());
        Files.move(envFile, aside);
        org.openziti.minecraft.ModLog.LOG.warn("zrok2 environment at {} had no identity; moved its environment.json to {}",
            root, aside.getFileName());
    }

    public static boolean exists(Path root) {
        return Files.isRegularFile(root.resolve("environment.json"))
            && Files.isRegularFile(identityFile(root));
    }

    public static Zrok2Environment load(Path root) throws IOException {
        if (!exists(root)) {
            throw new IOException("no zrok2 environment at " + root);
        }
        Path envFile = root.resolve("environment.json");
        JsonObject o = JsonParser.parseString(Files.readString(envFile, StandardCharsets.UTF_8)).getAsJsonObject();
        String token = string(o, "zrok_token");
        String zid = string(o, "ziti_identity");
        String api = string(o, "api_endpoint");
        if (token.isEmpty() || zid.isEmpty() || api.isEmpty()) {
            throw new IOException("zrok2 environment file " + envFile
                + " is missing zrok_token, ziti_identity, or api_endpoint");
        }
        return new Zrok2Environment(root, token, zid, api);
    }

    /**
     * Writes a freshly enabled environment in the CLI's layout. Every file is readable by the
     * owner only (see {@link PrivateFiles}). If a write fails, the identity it wrote is removed
     * again, so {@link #exists} never pairs it with an older environment.json: that environment
     * is disabled, and a retry must enable a new one.
     */
    static Zrok2Environment save(Path root, String accountToken, String envZId, String apiEndpoint,
                                 String identityJson) throws IOException {
        try {
            return write(root, accountToken, envZId, apiEndpoint, identityJson);
        } catch (IOException | RuntimeException e) {
            try {
                Files.deleteIfExists(identityFile(root));
            } catch (IOException d) {
                // Without environment.json, exists() is false all the same.
                try {
                    Files.deleteIfExists(root.resolve("environment.json"));
                } catch (IOException d2) {
                    e.addSuppressed(d2);
                }
                e.addSuppressed(d);
            }
            throw e;
        }
    }

    private static Zrok2Environment write(Path root, String accountToken, String envZId, String apiEndpoint,
                                          String identityJson) throws IOException {
        Files.createDirectories(identityFile(root).getParent());

        // environment.json goes last: exists() needs it, so an interrupted save is never taken
        // for an environment, and the next enable writes every file again.
        writePrivate(identityFile(root), identityJson);

        JsonObject metadata = new JsonObject();
        metadata.addProperty("v", METADATA_VERSION);
        writePrivate(root.resolve("metadata.json"), metadata.toString());

        JsonObject env = new JsonObject();
        env.addProperty("zrok_token", accountToken);
        env.addProperty("ziti_identity", envZId);
        env.addProperty("api_endpoint", apiEndpoint);
        writePrivate(root.resolve("environment.json"), env.toString());
        return new Zrok2Environment(root, accountToken, envZId, apiEndpoint);
    }

    public Path identityFile() {
        return identityFile(root);
    }

    public static Path identityFile(Path root) {
        return root.resolve("identities").resolve("environment.json");
    }

    private static void writePrivate(Path path, String content) throws IOException {
        PrivateFiles.write(path, content);
    }

    /** The string at {@code key}, or empty when it is missing or null. */
    static String string(JsonObject o, String key) {
        return o.has(key) && !o.get(key).isJsonNull() ? o.get(key).getAsString() : "";
    }
}
