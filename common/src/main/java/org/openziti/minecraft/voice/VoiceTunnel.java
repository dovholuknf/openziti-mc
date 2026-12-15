package org.openziti.minecraft.voice;

import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicLong;

/**
 * The wire format that carries Simple Voice Chat's UDP datagrams over the same OpenZiti service (or zrok share) as
 * the game. A voice connection starts with {@link #HELLO}; after that each datagram travels as a two-byte big-endian
 * length and the datagram, in both directions.
 *
 * <p>The first byte of {@link #HELLO} is 0, which a Minecraft client never sends first (it would be a packet of
 * length zero; the legacy server ping starts with 0xFE), so the host tells voice from game by that byte alone.
 */
public final class VoiceTunnel {

    /** Sent once by the joining side, right after the dial. */
    public static final byte[] HELLO = {0, 'O', 'Z', 'V', 1};

    /** Simple Voice Chat reads datagrams into a 4096-byte buffer and drops anything as big. */
    public static final int MAX_DATAGRAM = 4096;

    /** Datagrams this game received through a voice tunnel as a client; the live test checks voice used it. */
    public static final AtomicLong CLIENT_FRAMES_IN = new AtomicLong();

    private VoiceTunnel() {}

    /** True when {@code first} is the first byte of a voice connection rather than of a Minecraft one. */
    public static boolean isVoice(byte first) {
        return first == HELLO[0];
    }

    /** True when {@code head} (at least {@code HELLO.length} bytes) is the whole hello. */
    public static boolean isHello(byte[] head) {
        return head.length >= HELLO.length && Arrays.equals(Arrays.copyOf(head, HELLO.length), HELLO);
    }

    /** One datagram as a frame: two length bytes and the data. */
    public static byte[] frame(byte[] data, int offset, int length) {
        if (length < 0 || length > MAX_DATAGRAM) throw new IllegalArgumentException("datagram of " + length + " bytes");
        byte[] out = new byte[length + 2];
        out[0] = (byte) (length >>> 8);
        out[1] = (byte) length;
        System.arraycopy(data, offset, out, 2, length);
        return out;
    }

    /** The hello followed by the first frame, so a dial costs one write. */
    public static byte[] helloAnd(byte[] frame) {
        byte[] out = Arrays.copyOf(HELLO, HELLO.length + frame.length);
        System.arraycopy(frame, 0, out, HELLO.length, frame.length);
        return out;
    }

    /** Reads one frame; throws {@link EOFException} at a clean end of stream. */
    public static byte[] readFrame(InputStream in) throws IOException {
        DataInputStream d = in instanceof DataInputStream di ? di : new DataInputStream(in);
        int length = d.readUnsignedShort();
        if (length > MAX_DATAGRAM) throw new IOException("voice frame of " + length + " bytes");
        byte[] data = new byte[length];
        d.readFully(data);
        return data;
    }
}
