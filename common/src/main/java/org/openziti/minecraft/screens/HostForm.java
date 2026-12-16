package org.openziti.minecraft.screens;

import org.openziti.minecraft.ZitiMc;
import org.openziti.minecraft.config.ZitiMcConfig;
import org.openziti.minecraft.zrok2.Zrok2Tokens;

import java.util.List;

/**
 * The rule both host screens (Open to LAN up to 1.21.11, Host World on 26.x) follow when Start is pressed on a zrok
 * share: changing who can join remakes the share and drops every friend's access, so the player is asked first. The
 * screens lay out and draw; this decides and saves.
 */
public final class HostForm {

    /**
     * What Start was pressed with. {@code askFirst} is true when the share exists under this name and the open/closed
     * setting changed, and the player has not already agreed to that remake.
     */
    public record Choice(String name, String token, boolean open, String key, boolean askFirst) {}

    private HostForm() {}

    /**
     * Reads the form against the saved config and drops approvals that no longer apply. A remake approval names its
     * share and mode ({@link Zrok2Tokens#remakeKey}) and holds for a retry of that pair after a failed start; the
     * reservation clears it once it succeeds. Another share or mode drops it, and a new mode asks again.
     */
    public static Choice choose(ZitiMcConfig cfg, String shareInput, boolean open) {
        String name = Zrok2Tokens.name(shareInput);
        String before = Zrok2Tokens.name(cfg.zrok2ShareName);
        boolean sameShare = !name.isEmpty() && name.equals(before);
        boolean modeChanged = sameShare && open != cfg.zrok2ShareOpen;
        String key = name.isEmpty() ? "" : Zrok2Tokens.remakeKey(Zrok2Tokens.token(name), open);
        // Under the settings lock: a /publish committing an older start's share must not interleave.
        synchronized (ZitiMc.SETTINGS_LOCK) {
            if (!sameShare || modeChanged) cfg.zrok2RemakeShare = false;
            if (!key.equals(cfg.zrok2RemakeConfirmed)) cfg.zrok2RemakeConfirmed = "";
            return new Choice(name, name.isEmpty() ? "" : Zrok2Tokens.token(name), open, key,
                modeChanged && cfg.zrok2RemakeConfirmed.isEmpty());
        }
    }

    /** Saves the share fields; a /publish committing an older start's share must see all of this or none. */
    public static void save(ZitiMcConfig cfg, Choice choice, List<String> grants) {
        synchronized (ZitiMc.SETTINGS_LOCK) {
            cfg.zrok2ShareName = choice.name();
            cfg.zrok2ShareOpen = choice.open();
            cfg.zrok2AccessGrants = grants;
        }
    }

    /** The player agreed to the remake {@link #choose} asked about: records it, then saves. */
    public static void approve(ZitiMcConfig cfg, Choice choice, List<String> grants) {
        synchronized (ZitiMc.SETTINGS_LOCK) {
            cfg.zrok2RemakeConfirmed = choice.key();
            save(cfg, choice, grants);
        }
    }
}
