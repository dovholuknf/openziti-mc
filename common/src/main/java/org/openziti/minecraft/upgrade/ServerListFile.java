package org.openziti.minecraft.upgrade;

import org.openziti.minecraft.ModLog;
import com.google.common.net.HostAndPort;
import org.openziti.minecraft.address.ZitiServiceAddress;
import org.openziti.minecraft.net.Network;
import org.openziti.minecraft.net.NetworkHolder;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.net.IDN;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Tags the 0.4.x entries of {@code servers.dat} as OpenZiti, reading and writing the file itself rather than through
 * Minecraft's server list: vanilla swallows its own read and write errors, and its save moves the file aside before
 * the new one is in place. This reads every tag and writes them back unchanged, adding only
 * {@link NetworkHolder#NBT_NETWORK}; the new file replaces the old in one move and {@code servers.dat_old} is not
 * touched. Hidden entries (Direct Connect) are in the same list and are tagged too.
 *
 * <p>The NBT is read by hand, not with Minecraft's {@code NbtIo}: this class is shared by every Minecraft version, and
 * {@code NbtIo} and the tag accessors change signature between 1.20.1 and 26.x. The reader keeps every tag it does not
 * touch as it was, which is what lets this write the file back.
 */
final class ServerListFile {

    private static final int END = 0, BYTE = 1, SHORT = 2, INT = 3, LONG = 4, FLOAT = 5, DOUBLE = 6, BYTE_ARRAY = 7,
        STRING = 8, LIST = 9, COMPOUND = 10, INT_ARRAY = 11, LONG_ARRAY = 12;

    private ServerListFile() {}

    /** One NBT list: its element type and the elements. */
    record NbtList(int type, List<Object> items) {}

    /**
     * Tags each untagged entry that 0.4.x dialed over OpenZiti. Answers how many were tagged. Throws when the file
     * cannot be read or written, leaving it as it was.
     */
    static int tagOpenZitiEntries(Path file) throws IOException {
        byte[] bytes = Files.readAllBytes(file);
        Map<String, Object[]> root;
        String rootName;
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(bytes))) {
            if (in.readByte() != COMPOUND) throw new IOException(file + " does not start with a compound tag");
            rootName = in.readUTF();
            root = readCompound(in);
        } catch (EOFException e) {
            throw new IOException(file + " ends early", e);
        }
        Object[] servers = root.get("servers");
        if (servers == null) return 0;
        if ((int) servers[0] != LIST) throw new IOException(file + ": 'servers' is not a list");
        NbtList list = (NbtList) servers[1];
        if (list.type() != COMPOUND && !list.items().isEmpty()) throw new IOException(file + ": 'servers' holds no entries");
        int tagged = 0;
        for (Object o : list.items()) {
            @SuppressWarnings("unchecked") Map<String, Object[]> entry = (Map<String, Object[]>) o;
            if (entry.containsKey(NetworkHolder.NBT_NETWORK)) continue;
            Object[] ip = entry.get("ip");
            if (ip == null || (int) ip[0] != STRING) continue;
            String host = host((String) ip[1]);
            if (host == null || !ZitiServiceAddress.isZitiServiceName(host)) continue;
            entry.put(NetworkHolder.NBT_NETWORK, new Object[]{STRING, Network.OPENZITI.id});
            tagged++;
            Object[] name = entry.get("name");
            ModLog.LOG.info("[upgrade] Server entry '{}' ({}) is an OpenZiti service",
                name != null && (int) name[0] == STRING ? name[1] : "", ip[1]);
        }
        if (tagged == 0) return 0;
        ByteArrayOutputStream buf = new ByteArrayOutputStream(bytes.length + 64 * tagged);
        try (DataOutputStream out = new DataOutputStream(buf)) {
            out.writeByte(COMPOUND);
            out.writeUTF(rootName);
            writeCompound(out, root);
        }
        // A temp file of its own, so another writer can never truncate it before it is moved into place.
        Upgrade.writeAtomically(file, buf.toByteArray());
        return tagged;
    }

    /**
     * The host 0.4.x resolved, as Minecraft's {@code ServerAddress.parseString(address).getHost()} gives it: the
     * address parsed as host[:port], then the host through {@link IDN#toASCII(String)}, which turns full-width dots
     * ({@code play。example。net}) into ASCII ones. A host IDN refuses is blank, as in Minecraft.
     */
    static String host(String address) {
        if (address == null) return null;
        try {
            String host = HostAndPort.fromString(address).getHost();
            if (host.isEmpty()) return null;
            try {
                return IDN.toASCII(host);
            } catch (IllegalArgumentException notIdn) {
                return "";
            }
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    // -- NBT: each tag is {type, value}; compounds keep their order -----------------------------------------------

    private static Map<String, Object[]> readCompound(DataInputStream in) throws IOException {
        Map<String, Object[]> m = new LinkedHashMap<>();
        while (true) {
            int type = in.readByte();
            if (type == END) return m;
            String name = in.readUTF();
            m.put(name, new Object[]{type, readPayload(in, type)});
        }
    }

    private static Object readPayload(DataInputStream in, int type) throws IOException {
        switch (type) {
            case BYTE: return in.readByte();
            case SHORT: return in.readShort();
            case INT: return in.readInt();
            case LONG: return in.readLong();
            case FLOAT: return in.readFloat();
            case DOUBLE: return in.readDouble();
            case BYTE_ARRAY: {
                byte[] b = new byte[length(in)];
                in.readFully(b);
                return b;
            }
            case STRING: return in.readUTF();
            case LIST: {
                int elem = in.readByte();
                int n = length(in);
                List<Object> items = new ArrayList<>(Math.min(n, 1024));
                for (int i = 0; i < n; i++) items.add(readPayload(in, elem));
                return new NbtList(elem, items);
            }
            case COMPOUND: return readCompound(in);
            case INT_ARRAY: {
                int[] a = new int[length(in)];
                for (int i = 0; i < a.length; i++) a[i] = in.readInt();
                return a;
            }
            case LONG_ARRAY: {
                long[] a = new long[length(in)];
                for (int i = 0; i < a.length; i++) a[i] = in.readLong();
                return a;
            }
            default: throw new IOException("unknown NBT tag type " + type);
        }
    }

    private static int length(DataInputStream in) throws IOException {
        int n = in.readInt();
        if (n < 0 || n > 16 * 1024 * 1024) throw new IOException("NBT length " + n + " out of range");
        return n;
    }

    @SuppressWarnings("unchecked")
    private static void writeCompound(DataOutputStream out, Map<String, Object[]> m) throws IOException {
        for (Map.Entry<String, Object[]> e : m.entrySet()) {
            int type = (int) e.getValue()[0];
            out.writeByte(type);
            out.writeUTF(e.getKey());
            writePayload(out, type, e.getValue()[1]);
        }
        out.writeByte(END);
    }

    @SuppressWarnings("unchecked")
    private static void writePayload(DataOutputStream out, int type, Object v) throws IOException {
        switch (type) {
            case BYTE -> out.writeByte((byte) v);
            case SHORT -> out.writeShort((short) v);
            case INT -> out.writeInt((int) v);
            case LONG -> out.writeLong((long) v);
            case FLOAT -> out.writeFloat((float) v);
            case DOUBLE -> out.writeDouble((double) v);
            case BYTE_ARRAY -> {
                byte[] b = (byte[]) v;
                out.writeInt(b.length);
                out.write(b);
            }
            case STRING -> out.writeUTF((String) v);
            case LIST -> {
                NbtList l = (NbtList) v;
                out.writeByte(l.type());
                out.writeInt(l.items().size());
                for (Object o : l.items()) writePayload(out, l.type(), o);
            }
            case COMPOUND -> writeCompound(out, (Map<String, Object[]>) v);
            case INT_ARRAY -> {
                int[] a = (int[]) v;
                out.writeInt(a.length);
                for (int x : a) out.writeInt(x);
            }
            case LONG_ARRAY -> {
                long[] a = (long[]) v;
                out.writeInt(a.length);
                for (long x : a) out.writeLong(x);
            }
            default -> throw new IOException("unknown NBT tag type " + type);
        }
    }
}
