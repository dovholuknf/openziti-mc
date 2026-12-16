package org.openziti.minecraft.address;

import org.openziti.minecraft.net.Network;

import java.net.InetSocketAddress;

/**
 * An {@link InetSocketAddress} that smuggles a Ziti service name through Minecraft's
 * resolution pipeline. The Connection mixin pulls the service name back out at dial time
 * and asks the Ziti SDK to dial it directly, bypassing the TCP host/port the address
 * would otherwise carry.
 *
 * <p>Modeled after e4mc's "SmugglersInetSocketAddress" pattern: extending {@code
 * InetSocketAddress} (rather than introducing a new {@link java.net.SocketAddress}
 * subclass) lets the value flow through method signatures that expect
 * {@code InetSocketAddress} without any further changes.
 */
public final class ZitiSocketAddress extends InetSocketAddress {

    private final String serviceName;
    private final Network network;
    private final String identity;
    private final String refusal;

    /**
     * @param network  {@link Network#OPENZITI} or {@link Network#ZROK}
     * @param identity OpenZiti identity file, null for the default; unused for zrok
     */
    public ZitiSocketAddress(String serviceName, Network network, String identity) {
        this(serviceName, network, identity, null);
    }

    /** @param refusal why this address is not dialed (the join fails with it), or null */
    public ZitiSocketAddress(String serviceName, Network network, String identity, String refusal) {
        // Wildcard address, port 0. Never used for a real TCP connect because the
        // Connection mixin substitutes a ZitiAddress.Dial before any socket op runs.
        super(0);
        this.serviceName = serviceName;
        this.network = network;
        this.identity = identity;
        this.refusal = refusal;
    }

    public String getRefusal() {
        return refusal;
    }

    public Network getNetwork() {
        return network;
    }

    public String getIdentity() {
        return identity;
    }

    public String getServiceName() {
        return serviceName;
    }

    /**
     * Vanilla's ConnectScreen strips the address from a failure message with
     * {@code message.replaceAll(address.toString(), "")}, so this string is compiled as a
     * regex: brackets around "a-b" made an illegal range, the throw escaped, and the
     * player sat on "Connecting" with no error. Keep it free of regex syntax.
     */
    @Override
    public String toString() {
        return (network.id + ":" + serviceName).replaceAll("[\\\\\\[\\](){}*+?^$|]", "_");
    }
}
