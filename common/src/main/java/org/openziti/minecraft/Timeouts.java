package org.openziti.minecraft;

import java.time.Duration;

/** Every wait and deadline the mod chooses, in one place. Messages that name a time are built from these. */
public final class Timeouts {

    private Timeouts() {}

    /** The OpenZiti controller must report Active within this after a context is added. */
    public static final Duration WARMUP = Duration.ofSeconds(15);
    /** Publishing waits this long for a path to report before it gives up and says so. */
    public static final Duration AFTER_PUBLISH = Duration.ofSeconds(120);
    /** A bind with no router accepting it fails after this. */
    public static final Duration ROUTER_BIND = Duration.ofSeconds(45);
    /** A dial waits this long for its service to appear in the catalog, and the voice dial for its connect. */
    public static final Duration DIAL = Duration.ofSeconds(30);
    /** One zrok REST call. */
    public static final Duration ZROK_REST = Duration.ofSeconds(30);
    /** A failed zrok access is not retried for this long, so the server-list pinger does not hammer the API. */
    public static final Duration ACCESS_RETRY = Duration.ofSeconds(30);
    /** Why a zrok access failed is remembered this long, longer than the retry wait. */
    public static final Duration FAILURE_MEMORY = Duration.ofMinutes(5);
    /** Game exit waits at most this long for zrok to remove this game's accesses. */
    public static final Duration ZROK_RELEASE = Duration.ofSeconds(5);
    /** A ledger entry younger than this may belong to a game still starting, so clean-up leaves it. */
    public static final Duration CLEANUP_RACE = Duration.ofMinutes(10);
    /** A Ziti connection that sends nothing is closed after this. */
    public static final Duration UNDECIDED_CONNECTION = Duration.ofSeconds(30);
    /** The second game on a config folder waits this long for the upgrade lock. */
    public static final Duration UPGRADE_LOCK = Duration.ofSeconds(60);
}
