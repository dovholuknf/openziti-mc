package org.openziti.minecraft.zrok2;

/**
 * Turns the zrok2 controller's limit answers into messages a player can act on.
 *
 * <p>The controller (openziti/zrok, controller/share.go, enable.go, access.go,
 * createShareName.go) sends no limit error body. It answers:
 * <ul>
 *   <li>POST /enable over the environment limit: HTTP 401, empty body.</li>
 *   <li>POST /share over the share limit, or while the account is over its bandwidth: HTTP 401, empty body.</li>
 *   <li>POST /access over the frontends-per-share limit, or on a bandwidth-limited share: HTTP 404, empty body.</li>
 *   <li>POST /share/name (names limit): HTTP 409, "names limit reached; cannot reserve additional names".</li>
 *   <li>Rate limiting: HTTP 503 with a Retry-After header (some proxies use 429).</li>
 * </ul>
 * A 401 is also what a wrong account token gets, and a 404 also what a missing share gets, so
 * the caller passes in what it found out by asking the API.
 */
final class Zrok2Limits {

    enum Op { ENABLE, SHARE, ACCESS }

    /** myzrok.io free plan, from https://zrok.io/pricing/. Self-hosted controllers set their own. */
    static final String FREE_PLAN = "The free myzrok.io plan allows 25 environments, 50 shares, 50 private access"
        + " frontends and 5 GB of data per 24 hours.";

    private Zrok2Limits() {}

    /**
     * @param tokenWorks   true when GET /overview with the same token succeeded, false when it failed,
     *                     null when not asked
     * @param envExists    for SHARE: false when /overview does not list the environment the request used
     * @param shareExists  for ACCESS: true when /detail/share found the share in this account, false when
     *                     not (it may be another account's), null when not asked
     * @param shareLimited for ACCESS: the share's {@code limited} flag from /detail/share
     * @return the message to show, or null when {@code e} is not recognisably a limit answer
     */
    static String explain(Op op, Zrok2Client.Zrok2Exception e, Boolean tokenWorks, Boolean envExists,
                          Boolean shareExists, boolean shareLimited) {
        int status = e.status();
        if (status == 503 || status == 429) {
            if (e.retryAfter() == 0) return "zrok is rate limiting requests right now. Try again now.";
            if (e.retryAfter() > 0) {
                return "zrok is rate limiting requests right now. Try again in " + e.retryAfter() + " seconds.";
            }
            return "zrok is not answering properly right now (HTTP " + status + "). It may be rate limiting or down;"
                + " try again in a minute.";
        }
        if (e.getMessage() != null && e.getMessage().toLowerCase(java.util.Locale.ROOT).contains("limit reached")) {
            return "Your zrok account is out of reserved names (names limit reached). Delete one you do not"
                + " need with `zrok2 delete name`, or use a plan with more. " + FREE_PLAN;
        }
        switch (op) {
            case ENABLE:
                if (status == 401 && Boolean.TRUE.equals(tokenWorks)) {
                    return "zrok refused to add this computer: your account is at its environment limit. Delete an"
                        + " environment you no longer use in the zrok web console, then try again. " + FREE_PLAN;
                }
                return null;
            case SHARE:
                if (status == 401 && Boolean.TRUE.equals(tokenWorks) && Boolean.FALSE.equals(envExists)) {
                    return "This computer's zrok environment no longer exists in your account (it was deleted in"
                        + " the zrok web console). Move the zrok2 folder (zrok2Root, default ~/.zrok2) aside, keeping"
                        + " its apiEndpoint setting if you use your own zrok, then restart the game and enter"
                        + " your zrok enable token on the Add Server screen, or run `zrok2 enable`, to make a new one.";
                }
                if (status == 401 && Boolean.TRUE.equals(tokenWorks)) {
                    return "zrok refused to make the share: your account is at its share limit, or over its data"
                        + " limit for the last 24 hours. Delete shares you no longer use in the zrok web console"
                        + " (or `zrok2 delete share`), or wait for the 24 hours to pass. " + FREE_PLAN;
                }
                return null;
            case ACCESS:
                if (status != 404) return null;
                if (Boolean.TRUE.equals(shareExists) && shareLimited) {
                    return "This share is switched off because its owner is over their zrok data limit for the"
                        + " last 24 hours. Ask the host to wait, or try again later.";
                }
                if (Boolean.TRUE.equals(shareExists)) {
                    return "zrok refused the join: this share already has the most private accesses it allows"
                        + " (50 on the free plan). Each account removes the accesses it made (`zrok2 delete access`), so friends must remove their own old ones, or use a plan with more.";
                }
                // Not one of this account's shares: zrok gives the same 404 for a missing share and for a
                // host-side limit, so say both.
                return "zrok said not found for this share. Either the name is wrong, the host's share is gone, or"
                    + " the host is over a limit (too many accesses, or their 24-hour data limit)."
                    + " Check the name with the host, then try again later.";
            default:
                return null;
        }
    }
}
