package org.openziti.minecraft.net;

/**
 * Added to Minecraft's {@code ServerData} by a mixin, so each saved server remembers how it
 * is reached. Stored in servers.dat as extra keys that vanilla ignores.
 */
public interface NetworkHolder {
    /** Key in servers.dat for {@link Network#id}. */
    String NBT_NETWORK = "openzitiNetwork";
    /** Key in servers.dat for the OpenZiti identity file. */
    String NBT_IDENTITY = "openzitiIdentity";

    /** Null for an entry saved before the mod stored a network: the address decides. */
    Network openziti$network();

    void openziti$setNetwork(Network network);

    /** OpenZiti identity file for this server, null for the mod's default. */
    String openziti$identity();

    void openziti$setIdentity(String identity);

    /** Why the last ping could not reach this server, in words for the server list; null for none. */
    String openziti$pingNote();

    void openziti$setPingNote(String note);
}
