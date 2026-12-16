package org.openziti.minecraft;

import org.openziti.minecraft.config.ZitiMcConfig;
import org.openziti.minecraft.net.Network;
import org.openziti.minecraft.zrok2.Zrok2Mode;
import org.openziti.minecraft.zrok2.Zrok2Tokens;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * The share a host start reserves on zrok, and the rules that keep one start from overwriting another: each start
 * takes a {@link HostRequest}, only the latest one reaches zrok2 or saves what it got, and the save happens under
 * {@link ZitiMc#SETTINGS_LOCK}. Lock order is unchanged from ZitiMc: SHARE_LOCK (here) comes first, then the zrok2
 * work under it (ZROK_LOCK, the identity's locks), then SETTINGS_LOCK, only briefly and never across a REST call.
 * ZitiMc keeps the public names and delegates here.
 */
public final class ShareHost {
    private ShareHost() {}

    /**
     * The share settings one host start asked for, taken when the player pressed Start (or when
     * a listener picks its own service). Only the latest request reaches zrok2 or saves what it
     * answered, so a cancelled start cannot put its friend list on a later start's share or write
     * its share name over a later one's.
     */
    public record HostRequest(long id, String serviceName, String shareName, boolean open,
                              List<String> grants, boolean remakeShare, String remakeConfirmed) {}


    private static final java.util.concurrent.atomic.AtomicLong HOST_REQUESTS = new java.util.concurrent.atomic.AtomicLong();
    /** One share reserve or remake at a time: each reads and saves the share settings. */
    private static final Object SHARE_LOCK = new Object();
    /**
     * A share made for a start with no share name whose result was then dropped (a later start, a
     * closed screen, a failed context load). The next start with no name takes it instead of making
     * another.
     */
    private static final java.util.concurrent.atomic.AtomicReference<UnclaimedShare> UNCLAIMED_RANDOM_SHARE =
        new java.util.concurrent.atomic.AtomicReference<>();

    /** A random share no start has kept, and whether it was made open. */
    private record UnclaimedShare(String token, boolean open) {}

    /** Takes the settings for a new host start; it becomes the latest request. */
    static HostRequest hostRequest() {
        synchronized (ZitiMc.SETTINGS_LOCK) {
            ZitiMcConfig cfg = ZitiMc.config();
            return new HostRequest(HOST_REQUESTS.incrementAndGet(), cfg.serviceName, cfg.zrok2ShareName,
                cfg.zrok2ShareOpen, cfg.zrok2AccessGrants == null ? List.of() : List.copyOf(cfg.zrok2AccessGrants),
                cfg.zrok2RemakeShare, cfg.zrok2RemakeConfirmed);
        }
    }

    /** Whether no later start has replaced {@code request} and its screen has not given it up. */
    static boolean isLatest(HostRequest request) {
        return request.id() == HOST_REQUESTS.get();
    }

    /**
     * The share settings changed outside a start (Mod Menu): a start still running was asked for the old settings, so
     * it must send zrok2 nothing more, and its result is not saved. Call with {@link #SETTINGS_LOCK} held.
     */
    static void shareSettingsChanged() {
        HOST_REQUESTS.incrementAndGet();
    }

    /** The player left the screen of a start still preparing: it must not reach zrok2 or save anything. */
    static void abandon(HostRequest request) {
        HOST_REQUESTS.compareAndSet(request.id(), request.id() + 1);
    }


    /**
     * Reserves or checks the share {@code request} asked for, and answers its token; saves nothing.
     * A request that is no longer the latest when it gets the lock stops there, before any REST call.
     */
    static String reserveService(Network network, HostRequest request) throws IOException {
        if (network != Network.ZROK) return request.serviceName();
        synchronized (SHARE_LOCK) {
            if (!isLatest(request)) throw new SupersededException();
            String name = Zrok2Tokens.name(request.shareName());
            boolean mayRemake = !name.isEmpty() && (request.remakeShare()
                || Zrok2Tokens.remakeKey(Zrok2Tokens.token(name), request.open()).equals(request.remakeConfirmed()));
            String token;
            // Checked again right before anything that deletes a share or changes its grants: the player
            // may have left the screen, or started again, while this request was looking the share up.
            java.util.function.BooleanSupplier wanted = () -> isLatest(request);
            // Loaded once: each ZitiMc.zrok2() before it loads may send /enable, and the catch below must not send a second.
            Zrok2Mode z = ZitiMc.zrok2();
            Zrok2Mode.Reservation reservation = new Zrok2Mode.Reservation();
            try {
                if (!name.isEmpty()) {
                    token = z.reserveShare(Zrok2Tokens.token(name), request.open(), request.grants(), mayRemake, wanted, reservation);
                } else if (UNCLAIMED_RANDOM_SHARE.get() != null) {
                    UnclaimedShare unclaimed = UNCLAIMED_RANDOM_SHARE.get();
                    // Nobody was ever told its name, so a start in the other mode may remake it: no friend loses access.
                    token = z.reserveShare(unclaimed.token(), request.open(), request.grants(),
                        unclaimed.open() != request.open(), wanted, reservation);
                } else {
                    token = z.reserveRandomShare(request.open(), request.grants(), wanted);
                }
                if (name.isEmpty()) UNCLAIMED_RANDOM_SHARE.set(new UnclaimedShare(token, request.open()));
            } catch (IOException e) {
                // A failed remake may have put a new service under the token; the next try must see it.
                if (reservation.remade()) ZitiMc.reloadZrokContext("zrok2 share remake failed");
                throw e;
            }
            boolean remade = reservation.remade();
            // A remade share keeps its token but is a new service, so the context still holds the
            // deleted one under that name and every bind would fail with NOT_FOUND.
            if (remade || ZitiMc.zrokContext().getService(token) == null) {
                ZitiMc.reloadZrokContext("new zrok2 share '" + token + "'");
            }
            return token;
        }
    }

    /**
     * Saves the share a start reserved, on the thread that edits the settings (the client thread
     * for a screen), so nothing a later start saved in between is overwritten. Answers false, and
     * saves nothing, when a later start replaced {@code request} or its screen gave it up.
     */
    static boolean commitHost(HostRequest request, String token) {
        synchronized (ZitiMc.SETTINGS_LOCK) {
            return commitLocked(request, token);
        }
    }

    private static boolean commitLocked(HostRequest request, String token) {
        ZitiMcConfig cfg = ZitiMc.config();
        // A screen may have saved new settings and not yet taken its request: those settings win too.
        if (!isLatest(request) || !java.util.Objects.equals(request.shareName(), cfg.zrok2ShareName)
                || request.open() != cfg.zrok2ShareOpen || request.remakeShare() != cfg.zrok2RemakeShare
                || !java.util.Objects.equals(request.remakeConfirmed(), cfg.zrok2RemakeConfirmed)
                || !request.grants().equals(cfg.zrok2AccessGrants == null ? List.of() : cfg.zrok2AccessGrants)) {
            ZitiMc.LOG.info("A later host start replaced this one; not saving share '{}'", Zrok2Tokens.name(token));
            return false;
        }
        UNCLAIMED_RANDOM_SHARE.getAndUpdate(u -> u != null && u.token().equals(token) ? null : u);
        String savedName = Zrok2Tokens.name(token);
        if (!savedName.equals(cfg.zrok2ShareName) || cfg.zrok2RemakeShare || !cfg.zrok2RemakeConfirmed.isEmpty()) {
            cfg.zrok2ShareName = savedName;
            cfg.zrok2RemakeShare = false;
            cfg.zrok2RemakeConfirmed = "";
            // Only a share the config now names is safe from the start-up cleanup.
            if (ZitiMc.saveConfig() && ZitiMc.savedShareNameOnDisk(savedName)) {
                ZitiMc.LOG.info("Saved reserved zrok2 share name '{}' (token '{}') to config", savedName, token);
                confirmShare(token);
            }
        } else if (ZitiMc.savedShareNameOnDisk(savedName)) {
            confirmShare(token);
        }
        ZitiMc.setHostedShare(token);
        return true;
    }

    /** Clears the recovery record of a share the config now names. reserveService loaded zrok2 already. */
    private static void confirmShare(String token) {
        Zrok2Mode z = ZitiMc.zrok2OrNull();
        if (z != null) z.confirmShare(token);
    }
}
