package org.openziti.minecraft.net;

import java.util.Locale;

/** How a world is hosted or a server entry is reached. */
public enum Network {
    /** Plain TCP: the vanilla Internet / LAN path. */
    INTERNET("internet", "LAN", "Internet / LAN"),
    /** An OpenZiti service, through an identity file the player chooses. */
    OPENZITI("openziti", "OpenZiti", "OpenZiti"),
    /** A zrok share, through this computer's zrok2 environment. */
    ZROK("zrok", "zrok", "zrok");

    /** Stored in config and servers.dat. */
    public final String id;
    /** Label on the Open to LAN screen. */
    public final String hostLabel;
    /** Label on the Edit Server Info screen. */
    public final String joinLabel;

    Network(String id, String hostLabel, String joinLabel) {
        this.id = id;
        this.hostLabel = hostLabel;
        this.joinLabel = joinLabel;
    }

    public Network next() {
        Network[] all = values();
        return all[(ordinal() + 1) % all.length];
    }

    /** Null for blank or unknown values. */
    public static Network fromId(String id) {
        if (id == null) return null;
        String v = id.trim().toLowerCase(Locale.ROOT);
        for (Network n : values()) {
            if (n.id.equals(v)) return n;
        }
        return null;
    }
}
