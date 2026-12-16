package org.openziti.minecraft;

import org.openziti.ZitiContext;
import org.openziti.edge.model.DialBind;
import org.openziti.edge.model.ServiceDetail;
import org.openziti.minecraft.address.ZitiSocketAddress;
import org.openziti.minecraft.net.DialPlan;
import org.openziti.minecraft.net.Network;
import org.openziti.minecraft.zrok2.Zrok2Client;
import org.openziti.minecraft.zrok2.Zrok2Mode;
import org.openziti.minecraft.zrok2.Zrok2Tokens;

import java.io.IOException;

/** What a zrok dial needs before it starts: an access to the share, and a context that sees it. */
final class ZrokDial {
    private ZrokDial() {}

    /**
     * Runs before a dial, on the connecting thread. For zrok, treats the service as a share
     * token and makes sure this environment holds an access to it. A new access means a new
     * dial policy, which the SDK would only see on its next poll (about 60s, longer than MC's
     * connect timeout), so the context is reloaded.
     *
     * @throws DialRefusedException when the name cannot be a share or zrok2 refuses the access,
     *                               with a message the connect screen shows instead of dialing
     */
    static void prepare(ZitiSocketAddress address) {
        if (address.getNetwork() != Network.ZROK) return;
        String service = address.getServiceName();
        if (DialPlan.isPing()) {
            // A server-list ping never makes or removes a zrok2 access: only a join does. Loading
            // the environment removes this game's leftover accesses, so a ping only uses a context
            // that is already loaded and pings only a share it may already dial.
            ZitiContext loaded = ZitiMc.zrokContextOrNull();
            if (loaded != null && !service.equals(ZitiMc.zrok2HostedShare()) && canDialQuietly(loaded, service)) {
                return;
            }
            throw DialRefusedException.skippedPing();
        }
        // Already dialable, for example through an access made by the CLI: no new access needed.
        // A share this environment hosts is listed too, but for Bind only, so it still needs one.
        if (!service.equals(ZitiMc.zrok2HostedShare()) && dialable(service)) {
            return;
        }
        if (!Zrok2Tokens.isToken(service)) {
            String line = "Not a share name: use lowercase letters, digits, dashes.";
            ZrokStatus.failed(line);
            throw new DialRefusedException("'" + service + "' is not a zrok share name: share names are"
                + " " + Zrok2Tokens.TOKEN_RULE, line);
        }
        Zrok2Mode z;
        try {
            z = ZitiMc.zrok2();
        } catch (IOException e) {
            // Loading or enabling the environment failed (for example the account token was refused):
            // nothing to do with the host's friend list.
            ZitiMc.LOG.warn("zrok2 not available for '{}': {}", service, e.getMessage());
            throw new DialRefusedException("zrok is not set up on this computer: " + e.getMessage(), e.getMessage());
        }
        boolean created;
        try {
            // Not dialable although this game made an access: the host may have remade the share,
            // which deleted every access to it. Make a new one.
            if (!service.equals(ZitiMc.zrok2HostedShare())) z.forgetStaleAccess(service);
            created = z.ensureAccess(service);
        } catch (Zrok2Client.Zrok2Exception e) {
            // zrok2 answered: dialing cannot work, so the join fails now with what zrok2 said.
            ZitiMc.LOG.warn("zrok2 access to '{}' refused: {}", service, e.getMessage());
            if (e.explained()) {
                // The mod worked out which limit this is: show that, not the generic line for the status.
                ZrokStatus.failed(e.getMessage());
                throw new DialRefusedException(e.getMessage(), e.getMessage());
            }
            String[] why = refusal(e.status());
            ZrokStatus.failed(why[0]);
            throw new DialRefusedException(why[1], why[0]);
        } catch (IOException e) {
            // No answer (network, timeout): an access made elsewhere may still let the dial through.
            ZrokStatus.failed(e.getMessage());
            ZitiMc.LOG.warn("zrok2 access to '{}' failed; dialing anyway: {}", service, e.getMessage());
            return;
        }
        ZrokStatus.cleared();
        if (created && !dialable(service)) {
            ZitiMc.reloadZrokContext("new zrok2 access to '" + service + "'");
        }
    }

    /** A short line for the server screens and a full sentence for the join failure screen. */
    private static String[] refusal(int status) {
        return switch (status) {
            case 401, 403 -> new String[] {
                "No access to this share. Ask the host to add your email.",
                "The host has not allowed your zrok account to join this world. Ask them to add your"
                    + " zrok account's email to the world's friend list."};
            case 404 -> new String[] {
                "No zrok share has this name.",
                "No zrok share has this name. Check the Share Name with the host."};
            default -> new String[] {
                "zrok refused the join (HTTP " + status + ").",
                "zrok refused to let this game join (HTTP " + status + "). Try again later."};
        };
    }

    private static boolean dialable(String service) {
        try {
            return canDial(ZitiMc.zrokContext(), service);
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static boolean canDialQuietly(ZitiContext ctx, String service) {
        try {
            return canDial(ctx, service);
        } catch (RuntimeException e) {
            return false;
        }
    }

    /**
     * True when the context may dial the service. Listed is not enough: a share that this zrok
     * environment owns is listed for Bind (another game on the same machine may be hosting it),
     * and dialing it without an access fails with COULD_NOT_VALIDATE.
     */
    private static boolean canDial(ZitiContext ctx, String service) {
        ServiceDetail s = ctx.getService(service);
        return s != null && s.getPermissions() != null && s.getPermissions().contains(DialBind.DIAL);
    }
}
