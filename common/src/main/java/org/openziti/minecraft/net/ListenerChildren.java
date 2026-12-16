package org.openziti.minecraft.net;

import io.netty.channel.Channel;
import io.netty.channel.ChannelHandler;
import io.netty.channel.ChannelInitializer;
import io.netty.channel.group.ChannelGroup;
import io.netty.channel.group.DefaultChannelGroup;
import io.netty.util.AttributeKey;
import io.netty.util.concurrent.GlobalEventExecutor;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The child handler of one server listener: keeps every connection that listener accepted, and closes them all when
 * the listener closes. Vanilla only disconnects players already in the player list when it stops listening, so a peer
 * still logging in or configuring (or waiting in 26.3's pending queue) would otherwise finish joining a world that is
 * no longer open to friends. A peer the listener accepts after it closed is closed at once. Connections of another
 * listener, such as the one a retry opens, are never touched.
 *
 * <p>Closing the children is asynchronous, so a peer whose last configuration packet is already queued could still be
 * placed in the world before its connection closes. {@link #stopAll()} marks every open listener as stopping at once,
 * before vanilla closes them, and the server asks {@link #admits(Channel)} right before it places a new player.
 */
public final class ListenerChildren extends ChannelInitializer<Channel> {
    private static final AttributeKey<ListenerChildren> OWNER = AttributeKey.valueOf("openziti:listener-children");
    /** Every listener's children not closed yet. */
    private static final Set<ListenerChildren> OPEN = ConcurrentHashMap.newKeySet();

    private final ChannelHandler vanilla;
    private final ChannelGroup children = new DefaultChannelGroup(GlobalEventExecutor.INSTANCE);
    private volatile boolean closed;

    public ListenerChildren(ChannelHandler vanilla) {
        this.vanilla = vanilla;
    }

    /** Closes this handler's connections when {@code listener} closes. */
    public void closeWith(Channel listener) {
        OPEN.add(this);
        listener.closeFuture().addListener(f -> {
            closed = true;
            OPEN.remove(this);
            children.close();
        });
    }

    /**
     * Marks every open listener as stopping, on the calling thread: from now on none of their connections is admitted
     * as a player, though closing them happens later. For Stop Hosting, which closes every listener.
     */
    public static void stopAll() {
        for (ListenerChildren c : OPEN) c.closed = true;
    }

    /** False for a connection accepted by a listener that is stopping or closed; true for any other, local ones too. */
    public static boolean admits(Channel ch) {
        if (ch == null) return true;
        ListenerChildren owner = ch.attr(OWNER).get();
        return owner == null || !owner.closed;
    }

    @Override
    protected void initChannel(Channel ch) {
        // Added before the check: the listener closing between the two still closes it through the group.
        children.add(ch);
        ch.attr(OWNER).set(this);
        if (closed) {
            ch.close();
            return;
        }
        ch.pipeline().addFirst(new CloseQuiet());
        ch.pipeline().addLast(vanilla);
    }
}
