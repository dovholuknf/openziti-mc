package org.openziti.minecraft.config;

import me.shedaniel.autoconfig.ConfigData;
import me.shedaniel.autoconfig.annotation.Config;
import me.shedaniel.autoconfig.annotation.ConfigEntry;

import java.util.ArrayList;
import java.util.List;

/**
 * Cloth Config schema. The annotations drive the serializer; the actual settings
 * screen is hand-built in {@code ZitiMcModMenu} so we can show diagnostic status.
 *
 * <p>The client-side dial path is always active once the mod is installed. Only the
 * server-side bind is opt-in via {@link #serverEnabled}.
 */
@Config(name = "openziti")
public final class ZitiMcConfig implements ConfigData {

    @ConfigEntry.Gui.Tooltip
    @ConfigEntry.Gui.RequiresRestart
    public String identityPath = "config/openziti/identity.json";

    @ConfigEntry.Gui.Tooltip
    @ConfigEntry.Gui.RequiresRestart
    public boolean serverEnabled = false;

    @ConfigEntry.Gui.Tooltip
    @ConfigEntry.Gui.RequiresRestart
    public String serviceName = "openziti-mc";

    /**
     * Use a zrok2 environment instead of {@link #identityPath}. Joining a share token makes
     * a zrok2 private access; hosting makes a zrok2 private share. See ZROK2.md.
     */
    @ConfigEntry.Gui.Tooltip
    @ConfigEntry.Gui.RequiresRestart
    public boolean zrok2Mode = false;

    /**
     * The network a dedicated server or {@code /publish} hosts on when {@link #serverEnabled}:
     * {@code "openziti"} or {@code "zrok"}. Blank follows {@link #zrok2Mode}, as before this
     * setting. The settings screen sets this and leaves zrok2Mode alone, because zrok2Mode also
     * picks how old server entries with a dotless name are joined.
     */
    public String serverNetwork = "";

    /** zrok2 environment directory. Blank means {@code ~/.zrok2}, the CLI's default. */
    @ConfigEntry.Gui.RequiresRestart
    public String zrok2Root = "";

    /**
     * zrok2 account token. Read only when no environment exists at {@link #zrok2Root}; the
     * mod then enables one, so the zrok2 CLI is never needed. Cleared once the environment
     * loads, because the environment keeps its own copy.
     */
    @ConfigEntry.Gui.RequiresRestart
    public String zrok2AccountToken = "";

    /**
     * zrok2 API used when the mod enables a new environment. Blank picks it like the zrok2
     * CLI does: {@code ZROK2_API_ENDPOINT}, then {@code zrok2 config set apiEndpoint}, then
     * {@code https://api-v2.zrok.io}. Must be https.
     */
    @ConfigEntry.Gui.RequiresRestart
    public String zrok2ApiEndpoint = "";

    /**
     * Name of the reserved private share to host in zrok2 mode, for example {@code my-world}.
     * The share token is {@code ozmc-} plus this name. Created on first use and reused after
     * that. Lowercase letters, digits, and dashes, up to 27 characters. Blank makes up a random
     * name, which the mod then saves here.
     */
    @ConfigEntry.Gui.Tooltip
    @ConfigEntry.Gui.RequiresRestart
    public String zrok2ShareName = "";

    /**
     * Permission mode for the hosted share. False (closed) lets only your account and
     * {@link #zrok2AccessGrants} join; true (open) lets any zrok2 account that knows the token.
     */
    @ConfigEntry.Gui.Tooltip
    @ConfigEntry.Gui.RequiresRestart
    public boolean zrok2ShareOpen = false;

    /**
     * zrok2 account emails allowed to join a closed share. Kept in step with the share each
     * time the mod hosts it.
     */
    @ConfigEntry.Gui.Tooltip
    @ConfigEntry.Gui.RequiresRestart
    public List<String> zrok2AccessGrants = new ArrayList<>();

    /**
     * Lets the next host delete and remake the share when {@link #zrok2ShareOpen} no longer
     * matches it, because zrok2 cannot change that on an existing share. Every friend's
     * access is dropped and they must join again. If remaking a closed share open fails, the mod
     * tries, best effort, to make it closed again with the grants it last applied itself; grants
     * added with the zrok2 CLI or web console must be added again. For hand edits and dedicated servers; the mod
     * sets it back to false once the share is remade, and when the share name changes.
     */
    @ConfigEntry.Gui.Excluded
    public boolean zrok2RemakeShare = false;

    /** Logs the Ziti SDK at DEBUG (router choice, latencies) to latest.log and logs/openziti-mc.log. */
    @ConfigEntry.Gui.Tooltip
    public boolean networkDebug = false;

    /**
     * The share and mode the player agreed on a screen to remake
     * ({@link org.openziti.minecraft.zrok2.Zrok2Tokens#remakeKey}). Empty when none.
     */
    @ConfigEntry.Gui.Excluded
    public String zrok2RemakeConfirmed = "";

    /**
     * Network last picked on the Open to LAN screen ({@code internet}, {@code openziti}, or
     * {@code zrok}), so the screen opens on it next time.
     */
    @ConfigEntry.Gui.Excluded
    public String lanNetwork = "internet";
}
