package org.openziti.minecraft.zrok2;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;

/**
 * Minimal client for the zrok2 REST API ({@code <apiEndpoint>/api/v2}, spec in the zrok
 * repo at {@code specs/zrok.yml}). Covers only the calls zrok2 mode needs. Every call
 * blocks, so callers must stay off the render thread.
 */
public final class Zrok2Client {

    private static final String MEDIA_TYPE = "application/zrok.v1+json";
    private static final Duration TIMEOUT = Duration.ofSeconds(30);
    /** Longest part of an error body copied into an exception message. */
    private static final int MAX_ERROR_DETAIL = 300;

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(TIMEOUT).build();
    private final String baseUrl;
    private final String accountToken;

    /**
     * @throws IOException when {@code apiEndpoint} is not https: every call sends the account
     *                     token, which gives full control of the account
     */
    public Zrok2Client(String apiEndpoint, String accountToken) throws IOException {
        this.baseUrl = checkEndpoint(apiEndpoint) + "/api/v2";
        this.accountToken = accountToken;
    }

    /** POST /enable. Returns {@code identity} (the environment's zId) and {@code cfg} (identity JSON). */
    public JsonObject enable(String description, String host) throws IOException {
        JsonObject body = new JsonObject();
        body.addProperty("description", description);
        body.addProperty("host", host);
        return send("POST", "/enable", body).getAsJsonObject();
    }

    /** POST /disable. Deletes environment {@code envZId} from the account, with its shares and accesses. */
    public void disable(String envZId) throws IOException {
        JsonObject body = new JsonObject();
        body.addProperty("identity", envZId);
        send("POST", "/disable", body);
    }

    /** POST /access. Creates a private frontend and the dial policy for the environment. */
    public String access(String envZId, String shareToken, String bindAddress) throws IOException {
        JsonObject body = new JsonObject();
        body.addProperty("envZId", envZId);
        body.addProperty("shareToken", shareToken);
        body.addProperty("bindAddress", bindAddress);
        return send("POST", "/access", body).getAsJsonObject().get("frontendToken").getAsString();
    }

    /** DELETE /unaccess. Removes the frontend and its dial policy. */
    public void unaccess(String envZId, String shareToken, String frontendToken) throws IOException {
        send("DELETE", "/unaccess", unaccessBody(envZId, shareToken, frontendToken), TIMEOUT);
    }

    /** DELETE /unaccess that gives up after {@code timeout}, for game exit. */
    public void unaccess(String envZId, String shareToken, String frontendToken, Duration timeout)
            throws IOException {
        send("DELETE", "/unaccess", unaccessBody(envZId, shareToken, frontendToken), timeout);
    }

    /**
     * DELETE /unshare. Deletes the share, its OpenZiti service, and every access to it. The
     * token can be used again afterwards.
     */
    public void unshare(String envZId, String shareToken) throws IOException {
        JsonObject body = new JsonObject();
        body.addProperty("envZId", envZId);
        body.addProperty("shareToken", shareToken);
        send("DELETE", "/unshare", body);
    }

    private static JsonObject unaccessBody(String envZId, String shareToken, String frontendToken) {
        JsonObject body = new JsonObject();
        body.addProperty("envZId", envZId);
        body.addProperty("shareToken", shareToken);
        body.addProperty("frontendToken", frontendToken);
        return body;
    }

    /** PATCH /share. Adds and removes access grants (zrok2 account emails) on an existing share. */
    public void updateAccessGrants(String shareToken, List<String> add, List<String> remove) throws IOException {
        JsonObject body = new JsonObject();
        body.addProperty("shareToken", shareToken);
        body.add("addAccessGrants", array(add));
        body.add("removeAccessGrants", array(remove));
        send("PATCH", "/share", body);
    }

    /**
     * True when the share is in open permission mode. GET /detail/share does not say, so this
     * asks GET /shares for open shares whose token matches.
     */
    public boolean isShareOpen(String envZId, String shareToken) throws IOException {
        String query = "?envZId=" + URLEncoder.encode(envZId, StandardCharsets.UTF_8)
            + "&shareToken=" + URLEncoder.encode(shareToken, StandardCharsets.UTF_8)
            + "&permissionMode=open";
        JsonObject list = send("GET", "/shares" + query, null).getAsJsonObject();
        if (!list.has("shares") || !list.get("shares").isJsonArray()) return false;
        for (JsonElement e : list.getAsJsonArray("shares")) {
            // The filter is a substring match.
            if (shareToken.equals(Zrok2Environment.string(e.getAsJsonObject(), "shareToken"))) return true;
        }
        return false;
    }

    /**
     * POST /share for a private tcpTunnel share, like {@code zrok2 create share}. The share
     * stays until someone deletes it. A blank {@code privateShareToken} lets the controller
     * pick one. Returns the share token, which is also the OpenZiti service name.
     *
     * @param open         true for open permission mode (any zrok2 account may access);
     *                     false for closed (only the owner and {@code accessGrants})
     * @param accessGrants zrok2 account emails allowed to access a closed share
     */
    public String sharePrivateTcp(String envZId, String privateShareToken, String target,
                                  boolean open, List<String> accessGrants) throws IOException {
        JsonObject body = new JsonObject();
        body.addProperty("envZId", envZId);
        body.addProperty("shareMode", "private");
        body.addProperty("backendMode", "tcpTunnel");
        body.addProperty("target", target);
        // Required: the controller answers a bare HTTP 500 when authScheme is missing.
        body.addProperty("authScheme", "none");
        body.addProperty("permissionMode", open ? "open" : "closed");
        if (privateShareToken != null && !privateShareToken.isBlank()) {
            body.addProperty("privateShareToken", privateShareToken);
        }
        if (!open && accessGrants != null && !accessGrants.isEmpty()) {
            body.add("accessGrants", array(accessGrants));
        }
        return send("POST", "/share", body).getAsJsonObject().get("shareToken").getAsString();
    }

    /**
     * True when GET /overview shows that environment {@code envZId} of this account no longer
     * has frontend {@code frontendToken}. False when it still does, or when the environment is
     * not in this account's list (another account's, or gone), since then nothing confirms it.
     * /unaccess answers 404 both for a missing frontend and for a failed lookup or delete, so a
     * 404 alone does not prove the access is gone.
     */
    public boolean frontendConfirmedGone(String envZId, String frontendToken) throws IOException {
        JsonObject overview = send("GET", "/overview", null).getAsJsonObject();
        if (!overview.has("environments") || !overview.get("environments").isJsonArray()) return false;
        for (JsonElement e : overview.getAsJsonArray("environments")) {
            JsonObject ear = e.getAsJsonObject();
            JsonObject env = ear.has("environment") && ear.get("environment").isJsonObject()
                ? ear.getAsJsonObject("environment") : null;
            if (env == null || !envZId.equals(Zrok2Environment.string(env, "zId"))) continue;
            if (!ear.has("frontends") || !ear.get("frontends").isJsonArray()) return true;
            for (JsonElement f : ear.getAsJsonArray("frontends")) {
                if (frontendToken.equals(Zrok2Environment.string(f.getAsJsonObject(), "frontendToken"))) return false;
            }
            return true;
        }
        return false;
    }

    /**
     * GET /detail/share/{token}. Returns null when the share does not exist in any of this
     * account's environments.
     */
    public JsonObject shareDetail(String shareToken) throws IOException {
        try {
            return send("GET", "/detail/share/" + URLEncoder.encode(shareToken, StandardCharsets.UTF_8), null)
                .getAsJsonObject();
        } catch (Zrok2Exception e) {
            if (e.status() == 404) return null;
            throw e;
        }
    }

    private JsonElement send(String method, String path, JsonObject body) throws IOException {
        return send(method, path, body, TIMEOUT);
    }

    private JsonElement send(String method, String path, JsonObject body, Duration timeout) throws IOException {
        HttpRequest.BodyPublisher publisher = body == null
            ? HttpRequest.BodyPublishers.noBody()
            : HttpRequest.BodyPublishers.ofString(body.toString(), StandardCharsets.UTF_8);
        HttpRequest.Builder req = HttpRequest.newBuilder(URI.create(baseUrl + path))
            .timeout(timeout)
            .header("Accept", MEDIA_TYPE)
            .header("x-token", accountToken)
            .method(method, publisher);
        if (body != null) {
            req.header("Content-Type", MEDIA_TYPE);
        }
        HttpResponse<String> resp;
        try {
            resp = http.send(req.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            throw new IOException("zrok2 " + method + " " + path + " interrupted", ie);
        } catch (IOException e) {
            // A refused or dropped connection has no message of its own ("ConnectException: null").
            throw new IOException("zrok2 " + method + " " + path + " failed: could not reach " + baseUrl + " ("
                + e.getClass().getSimpleName() + (e.getMessage() == null ? "" : ": " + e.getMessage())
                + "). Check this computer's internet connection and the zrok2 API address.", e);
        }
        int code = resp.statusCode();
        if (code < 200 || code >= 300) {
            String detail = errorDetail(resp.body());
            if (detail.length() > MAX_ERROR_DETAIL) {
                detail = detail.substring(0, MAX_ERROR_DETAIL) + "...";
            }
            int retryAfter = resp.headers().firstValue("Retry-After").map(Zrok2Client::parseSeconds).orElse(-1);
            throw new Zrok2Exception(code, "zrok2 " + method + " " + path + " failed: HTTP " + code
                + (detail.isEmpty() ? "" : " " + detail), retryAfter);
        }
        String text = resp.body();
        return text == null || text.isBlank() ? new JsonObject() : JsonParser.parseString(text);
    }

    /**
     * What an error body says, for logs and screens: the message of a JSON error, or the
     * first line of text. The account token is cut out, in case a proxy echoes the request.
     */
    private String errorDetail(String body) {
        String text = body == null ? "" : body.trim();
        try {
            JsonElement e = JsonParser.parseString(text);
            if (e.isJsonPrimitive()) {
                text = e.getAsString();
            } else if (e.isJsonObject()) {
                JsonObject o = e.getAsJsonObject();
                text = Zrok2Environment.string(o, "message");
                if (text.isEmpty()) text = Zrok2Environment.string(o, "error");
            } else {
                text = "";
            }
        } catch (RuntimeException notJson) {
            int nl = text.indexOf('\n');
            if (nl >= 0) text = text.substring(0, nl);
        }
        if (accountToken != null && !accountToken.isBlank()) text = text.replace(accountToken, "<account token>");
        return text.trim();
    }

    /**
     * The three HTTP date formats RFC 9110 requires a recipient to accept. The RFC 850 form has a
     * two-digit year, read in the 50 years around now (RFC 9110 5.6.7); asctime pads a one-digit day with a space.
     */
    private static java.util.List<java.time.format.DateTimeFormatter> httpDates() {
        int base = java.time.Year.now(java.time.ZoneOffset.UTC).getValue() - 50;
        java.time.format.DateTimeFormatter rfc850 = new java.time.format.DateTimeFormatterBuilder()
            .parseCaseInsensitive()
            .appendPattern("EEEE, dd-MMM-")
            .appendValueReduced(java.time.temporal.ChronoField.YEAR, 2, 2, base)
            .appendPattern(" HH:mm:ss zzz")
            .toFormatter(java.util.Locale.US);
        java.time.format.DateTimeFormatter asctime = new java.time.format.DateTimeFormatterBuilder()
            .parseCaseInsensitive()
            .appendPattern("EEE MMM ppd HH:mm:ss yyyy")
            .toFormatter(java.util.Locale.US)
            .withZone(java.time.ZoneOffset.UTC);
        return java.util.List.of(java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME, rfc850, asctime);
    }

    /** Retry-After as seconds: a number, or an HTTP date. -1 when absent or unreadable; 0 is kept. */
    private static int parseSeconds(String v) {
        String t = v.trim();
        try {
            return Math.max(0, Integer.parseInt(t));
        } catch (NumberFormatException e) {
            for (java.time.format.DateTimeFormatter f : httpDates()) {
                try {
                    long ms = java.time.ZonedDateTime.parse(t, f).toInstant().toEpochMilli() - System.currentTimeMillis();
                    return (int) Math.max(0, Math.min(Integer.MAX_VALUE, (ms + 999) / 1000));
                } catch (RuntimeException bad) {
                    // try the next format
                }
            }
            return -1;
        }
    }

    /** GET /overview: every environment of the account with its shares and frontends (accesses). */
    public JsonObject overview() throws IOException {
        return send("GET", "/overview", null).getAsJsonObject();
    }

    /** DELETE /unshare; a 404 (already gone) counts as done. */
    public void unshareQuietly(String envZId, String shareToken) throws IOException {
        try {
            unshare(envZId, shareToken);
        } catch (Zrok2Exception e) {
            if (e.status() != 404) throw e;
        }
    }

    private static JsonArray array(List<String> values) {
        JsonArray a = new JsonArray();
        if (values != null) values.forEach(a::add);
        return a;
    }

    /** Returns the endpoint without a trailing slash. Only https is allowed. */
    static String checkEndpoint(String apiEndpoint) throws IOException {
        String s = apiEndpoint == null ? "" : apiEndpoint.trim();
        while (s.endsWith("/")) s = s.substring(0, s.length() - 1);
        URI uri;
        try {
            uri = URI.create(s);
        } catch (IllegalArgumentException e) {
            throw new IOException("zrok2 API endpoint '" + s + "' is not a URL", e);
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(java.util.Locale.ROOT);
        String host = uri.getHost() == null ? "" : uri.getHost();
        if (scheme.equals("https") && !host.isEmpty()) return s;
        throw new IOException("zrok2 API endpoint '" + s + "' must be https:"
            + " the mod sends your zrok2 account token on every call");
    }

    /** Non-2xx answer from the zrok2 API. */
    public static final class Zrok2Exception extends IOException {
        private final int status;
        private final int retryAfter;
        private boolean explained;

        Zrok2Exception(int status, String message) {
            this(status, message, -1);
        }

        Zrok2Exception(int status, String message, int retryAfter) {
            super(message);
            this.status = status;
            this.retryAfter = retryAfter;
        }

        /** True when {@code getMessage()} was written by the mod to explain a limit, and is safe to show as is. */
        public boolean explained() {
            return explained;
        }

        Zrok2Exception explain() {
            this.explained = true;
            return this;
        }

        /** Seconds the Retry-After header asked to wait, or -1 when absent. */
        public int retryAfter() {
            return retryAfter;
        }

        public int status() {
            return status;
        }
    }
}
