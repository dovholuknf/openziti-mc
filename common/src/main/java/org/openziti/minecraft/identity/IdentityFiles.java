package org.openziti.minecraft.identity;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import org.openziti.minecraft.ZitiMc;

import org.openziti.util.CertsKt;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.security.Key;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.util.Collections;
import java.util.List;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Locale;

/**
 * OpenZiti identity files the player picks. A {@code .json} is an enrolled identity and is
 * used as is. A {@code .jwt} is a one-time enrollment token: the mod enrolls it and saves the
 * identity as a {@code .json} in {@code config/openziti/}.
 */
public final class IdentityFiles {

    private IdentityFiles() {}

    public static Path dir() {
        return Paths.get("config", ZitiMc.MOD_ID);
    }

    /** What the player reads when a file is not an enrolled identity. The file's text never goes to the log. */
    public static final String NOT_AN_IDENTITY =
        "This file is not an enrolled OpenZiti identity. Choose the .json from enrolling, or drop the .jwt.";

    /** Largest identity, key or certificate file the mod reads; an enrolled identity is a few KB. */
    static final int MAX_BYTES = 1 << 20;

    /** SDK 0.29+ names a key store identity by its whole subject, 0.28.1 by its common name. */
    private static final boolean SUBJECT_ALIAS = classExists("org.openziti.IdentityConfig");

    /**
     * What {@link #check} found: {@code problem} is null when the file can be loaded, and then
     * {@code keystore} holds the identity, built from one read of the file. The SDK loads that
     * key store and never reads the file, so it cannot log a file the mod did not check.
     */
    public record Checked(String problem, KeyStore keystore) {
        static Checked bad(String problem) {
            return new Checked(problem, null);
        }
    }

    /** Null when {@code file} can be loaded as an identity, else what the player reads. */
    public static String problem(Path file) {
        return check(file).problem();
    }

    /**
     * Reads {@code file} once and builds the identity's key store, as the SDK would: strict
     * JSON (UTF-8, -16 or -32) with a {@code ztAPI} and an {@code id} whose {@code key},
     * {@code cert} and {@code ca} are PEM, {@code pem:} and PEM, or a {@code file://} reference
     * to PEM, or a PKCS#12 key store with no password. The key and certificates are parsed here,
     * so a file the SDK would refuse is refused when it is picked. Nothing here logs: parser
     * messages can quote the file, key and all.
     */
    public static Checked check(Path file) {
        byte[] b;
        try {
            b = readBounded(file);
        } catch (IOException ioe) {
            return Checked.bad("Cannot read " + file.getFileName() + ".");
        }
        KeyStore ks;
        try {
            ks = b == null ? null : isKeyStore(b) ? fromKeyStore(b) : fromJson(b, file);
        } catch (Exception | LinkageError e) {
            ks = null;
        }
        return ks == null ? Checked.bad(NOT_AN_IDENTITY) : new Checked(null, ks);
    }

    /** The file's bytes, or null when it holds more than {@link #MAX_BYTES}, even if it grew while read. */
    static byte[] readBounded(Path file) throws IOException {
        try (InputStream in = Files.newInputStream(file)) {
            byte[] b = in.readNBytes(MAX_BYTES + 1);
            return b.length > MAX_BYTES ? null : b;
        }
    }

    private static KeyStore fromJson(byte[] b, Path file) throws Exception {
        String text = decode(b);
        JsonObject o = text == null ? null : strictObject(text);
        if (o == null) return null;
        String api = string(o, "ztAPI");
        JsonElement idElement = o.get("id");
        if (api == null || idElement == null || !idElement.isJsonObject()) return null;
        URI controller = URI.create(api.trim());
        if (controller.getHost() == null) return null;
        JsonObject id = idElement.getAsJsonObject();
        String key = credential(id, "key", file);
        String cert = credential(id, "cert", file);
        // 0.28.1 trusts the JVM's CAs when the identity has none; 0.29+ requires id.ca.
        boolean hasCa = id.has("ca") && !id.get("ca").isJsonNull();
        String ca = hasCa ? credential(id, "ca", file) : null;
        if (key == null || cert == null || (ca == null && (SUBJECT_ALIAS || hasCa))) return null;

        PrivateKey pk = CertsKt.readKey(new StringReader(key));
        List<X509Certificate> certs = CertsKt.readCerts(cert);
        List<X509Certificate> cas = ca == null ? List.of() : CertsKt.readCerts(ca);
        if (pk == null || certs == null || certs.isEmpty() || cas == null || (SUBJECT_ALIAS && cas.isEmpty())) return null;
        if (!keyMatches(pk, certs.get(0))) return null;

        // The same key store the SDK makes from an identity file (UtilKt.keystoreFromConfig).
        String alias = "ziti://" + controller.getHost() + ":" + controller.getPort() + "/" + aliasName(certs.get(0));
        // The SDK skips a key whose alias is not a URI, and the identity would load with none.
        if (!isZitiAlias(alias)) return null;
        KeyStore ks = KeyStore.getInstance("PKCS12");
        ks.load(null, null);
        ks.setEntry(alias, new KeyStore.PrivateKeyEntry(pk, certs.toArray(new X509Certificate[0])),
            new KeyStore.PasswordProtection(new char[0]));
        for (X509Certificate c : cas) ks.setCertificateEntry(alias + "-ca-" + c.getSerialNumber(), c);
        return ks;
    }

    /**
     * A PKCS#12 (DER, first byte 0x30) or JKS (magic FEEDFEED) key store. The SDKs load both
     * through Java's PKCS12 key store, which also reads JKS.
     */
    private static boolean isKeyStore(byte[] b) {
        return (b.length > 0 && b[0] == 0x30) || starts(b, 0xFE, 0xED, 0xFE, 0xED);
    }

    /** A PKCS#12 or JKS key store with no password, cut down to its first OpenZiti identity and the certificates. */
    private static KeyStore fromKeyStore(byte[] b) throws Exception {
        KeyStore in = KeyStore.getInstance("PKCS12");
        in.load(new ByteArrayInputStream(b), new char[0]);
        String alias = null;
        for (String a : Collections.list(in.aliases())) {
            if (alias == null && in.isKeyEntry(a) && isZitiAlias(a)) alias = a;
        }
        if (alias == null) return null;
        Key key = in.getKey(alias, new char[0]);
        Certificate[] chain = in.getCertificateChain(alias);
        if (!(key instanceof PrivateKey pk) || chain == null || chain.length == 0) return null;
        if (!(chain[0] instanceof X509Certificate leaf) || !keyMatches(pk, leaf)) return null;
        KeyStore out = KeyStore.getInstance("PKCS12");
        out.load(null, null);
        out.setEntry(alias, new KeyStore.PrivateKeyEntry(pk, chain), new KeyStore.PasswordProtection(new char[0]));
        for (String a : Collections.list(in.aliases())) {
            if (in.isCertificateEntry(a)) out.setCertificateEntry(a, in.getCertificate(a));
        }
        return out;
    }

    private static String aliasName(X509Certificate cert) throws Exception {
        if (SUBJECT_ALIAS) return cert.getSubjectX500Principal().getName();
        return legacyAliasName(cert);
    }

    /**
     * What 0.28.1 names the identity, by its own steps: {@code new X500Name(subjectDN.name)
     * .getRDNs(BCStyle.CN)[0].getFirst().getValue()}. The first value of a multi-valued RDN
     * that holds a CN can be another attribute, and 0.28.1 takes it all the same. Bouncy Castle
     * comes with the SDK at run time only, so it is reached by reflection.
     */
    @SuppressWarnings("deprecation")
    private static String legacyAliasName(X509Certificate cert) throws Exception {
        ClassLoader cl = IdentityFiles.class.getClassLoader();
        Class<?> x500Name = Class.forName("org.bouncycastle.asn1.x500.X500Name", true, cl);
        Class<?> oid = Class.forName("org.bouncycastle.asn1.ASN1ObjectIdentifier", true, cl);
        Object cn = Class.forName("org.bouncycastle.asn1.x500.style.BCStyle", true, cl).getField("CN").get(null);
        Object name = x500Name.getConstructor(String.class).newInstance(cert.getSubjectDN().getName());
        Object[] rdns = (Object[]) x500Name.getMethod("getRDNs", oid).invoke(name, cn);
        if (rdns == null || rdns.length == 0) throw new IllegalArgumentException("no CN");
        Object first = rdns[0].getClass().getMethod("getFirst").invoke(rdns[0]);
        Object value = first.getClass().getMethod("getValue").invoke(first);
        Object primitive = Class.forName("org.bouncycastle.asn1.ASN1Encodable", true, cl)
            .getMethod("toASN1Primitive").invoke(value);
        return primitive.toString();
    }

    /** True when {@code alias} is a ziti:// URI, as the SDK requires of an identity's key entry. */
    private static boolean isZitiAlias(String alias) {
        try {
            return "ziti".equals(URI.create(alias).getScheme());
        } catch (RuntimeException e) {
            return false;
        }
    }

    /**
     * True when {@code key} is the private half of the certificate's public key: a signature it
     * makes verifies with the certificate. A pair that does not match cannot authenticate.
     */
    static boolean keyMatches(PrivateKey key, X509Certificate cert) {
        String alg = switch (key.getAlgorithm().toUpperCase(Locale.ROOT)) {
            case "EC", "ECDSA" -> "SHA256withECDSA";
            case "RSA" -> "SHA256withRSA";
            case "RSASSA-PSS" -> "RSASSA-PSS";
            case "ED25519", "EDDSA" -> "Ed25519";
            case "ED448" -> "Ed448";
            default -> null;
        };
        if (alg == null) return false;
        try {
            byte[] data = "openziti-mc key check".getBytes(StandardCharsets.US_ASCII);
            java.security.Signature sign = java.security.Signature.getInstance(alg);
            if (alg.equals("RSASSA-PSS")) {
                sign.setParameter(new java.security.spec.PSSParameterSpec("SHA-256", "MGF1",
                    java.security.spec.MGF1ParameterSpec.SHA256, 32, 1));
            }
            sign.initSign(key);
            sign.update(data);
            byte[] sig = sign.sign();
            java.security.Signature verify = java.security.Signature.getInstance(alg);
            if (alg.equals("RSASSA-PSS")) {
                verify.setParameter(new java.security.spec.PSSParameterSpec("SHA-256", "MGF1",
                    java.security.spec.MGF1ParameterSpec.SHA256, 32, 1));
            }
            verify.initVerify(cert.getPublicKey());
            verify.update(data);
            return verify.verify(sig);
        } catch (Exception e) {
            return false;
        }
    }

    private static String string(JsonObject o, String name) {
        JsonElement v = o.get(name);
        if (v == null || !v.isJsonPrimitive() || !v.getAsJsonPrimitive().isString()) return null;
        String s = v.getAsString();
        return s.isBlank() ? null : s;
    }

    /**
     * The PEM text of {@code id.<name>}: bare PEM or {@code pem:} and PEM as the SDK takes them,
     * or the text of a {@code file://} reference, read here. Null when it is none of those.
     */
    private static String credential(JsonObject id, String name, Path identity) {
        String value = string(id, name);
        if (value == null) return null;
        value = value.trim();
        if (value.startsWith("pem:")) return value.substring("pem:".length());
        if (!value.startsWith("file://")) return value;
        Path ref;
        try {
            ref = Paths.get(URI.create(value));
        } catch (RuntimeException notUri) {
            try {
                ref = Paths.get(value.substring("file://".length()));
            } catch (RuntimeException notPath) {
                return null;
            }
        }
        Path dir = identity.toAbsolutePath().getParent();
        if (!ref.isAbsolute() && dir != null) ref = dir.resolve(ref);
        try {
            byte[] b = Files.isRegularFile(ref) ? readBounded(ref) : null;
            return b == null ? null : new String(b, StandardCharsets.UTF_8);
        } catch (IOException e) {
            return null;
        }
    }

    private static boolean classExists(String name) {
        try {
            Class.forName(name, false, IdentityFiles.class.getClassLoader());
            return true;
        } catch (ClassNotFoundException | LinkageError e) {
            return false;
        }
    }

    /** One JSON object and nothing after it, parsed strictly; null when the text is anything else. */
    private static JsonObject strictObject(String text) {
        try (JsonReader r = new JsonReader(new StringReader(text))) {
            r.setLenient(false);
            JsonElement e = new Gson().getAdapter(JsonElement.class).read(r);
            if (r.peek() != JsonToken.END_DOCUMENT || e == null || !e.isJsonObject()) return null;
            return e.getAsJsonObject();
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    /** The text of JSON in UTF-8, -16 or -32, found by its BOM or by where its first character's zero bytes fall. */
    static String decode(byte[] b) {
        int skip = 0;
        Charset cs;
        if (starts(b, 0xEF, 0xBB, 0xBF)) {
            cs = StandardCharsets.UTF_8;
            skip = 3;
        } else if (starts(b, 0x00, 0x00, 0xFE, 0xFF)) {
            cs = Charset.forName("UTF-32BE");
            skip = 4;
        } else if (starts(b, 0xFF, 0xFE, 0x00, 0x00)) {
            cs = Charset.forName("UTF-32LE");
            skip = 4;
        } else if (starts(b, 0xFE, 0xFF)) {
            cs = StandardCharsets.UTF_16BE;
            skip = 2;
        } else if (starts(b, 0xFF, 0xFE)) {
            cs = StandardCharsets.UTF_16LE;
            skip = 2;
        } else if (b.length >= 4 && b[0] == 0 && b[1] == 0 && b[2] == 0) {
            cs = Charset.forName("UTF-32BE");
        } else if (b.length >= 4 && b[1] == 0 && b[2] == 0 && b[3] == 0) {
            cs = Charset.forName("UTF-32LE");
        } else if (b.length >= 2 && b[0] == 0) {
            cs = StandardCharsets.UTF_16BE;
        } else if (b.length >= 2 && b[1] == 0) {
            cs = StandardCharsets.UTF_16LE;
        } else {
            cs = StandardCharsets.UTF_8;
        }
        try {
            return cs.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(b, skip, b.length - skip))
                .toString();
        } catch (CharacterCodingException e) {
            return null;
        }
    }

    private static boolean starts(byte[] b, int... prefix) {
        if (b.length < prefix.length) return false;
        for (int i = 0; i < prefix.length; i++) {
            if ((b[i] & 0xFF) != prefix[i]) return false;
        }
        return true;
    }

    public static boolean isJwt(Path p) {
        return p != null && p.getFileName() != null
            && p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".jwt");
    }

    /** The {@code .json} this mod saves when it enrolls {@code jwt}. May not exist. */
    public static Path savedFor(Path jwt) {
        return dir().resolve(jsonName(base(jwt), ""));
    }

    private static String base(Path jwt) {
        String name = jwt.getFileName().toString();
        return name.substring(0, name.length() - ".jwt".length());
    }

    /** Most file systems allow 255 bytes in a name; a .jwt that long has no room for ".json". */
    private static final int MAX_NAME_BYTES = 255;

    /** {@code base + suffix + ".json"}, with {@code base} cut short to fit {@link #MAX_NAME_BYTES}. */
    private static String jsonName(String base, String suffix) {
        String tail = suffix + ".json";
        int room = MAX_NAME_BYTES - tail.getBytes(StandardCharsets.UTF_8).length;
        while (base.getBytes(StandardCharsets.UTF_8).length > room) {
            base = base.substring(0, base.offsetByCodePoints(base.length(), -1));
        }
        return base + tail;
    }

    /**
     * Enrolls {@code jwt} and saves the identity. Returns the new {@code .json}. Fails with a
     * message that says a used token cannot be enrolled again, and names the {@code .json}
     * this mod saved from it before, if there is one.
     */
    public static Path enroll(Path jwt) throws IOException {
        if (!Files.isRegularFile(jwt)) throw new IOException("Identity file not found: " + jwt);
        Path out = reserveOutput(jwt);
        String id;
        try {
            id = ZitiEnroll.enroll(Files.readString(jwt, StandardCharsets.UTF_8).trim());
        } catch (Throwable t) {
            release(out);
            Path before = savedFor(jwt);
            String hint = Files.isRegularFile(before) && before.toFile().length() > 0
                ? " If this .jwt was enrolled before, choose " + before.toAbsolutePath() + " instead."
                : " A .jwt works only once: if it was used already, ask for a new one or choose the .json"
                    + " made from it.";
            // The SDK's token parser quotes the file in its messages, so neither they nor the
            // cause reach the log or the player: the exception's class only, and fixed words.
            ZitiMc.LOG.warn("Enrolling {} failed ({})", jwt, t.getClass().getName());
            throw new IOException("Could not enroll " + jwt.getFileName() + ": " + reason(t) + "." + hint);
        }
        // The identity holds its private key.
        try {
            PrivateFiles.write(out, id);
        } catch (IOException | RuntimeException e) {
            release(out);
            throw e;
        }
        ZitiMc.LOG.info("Enrolled {} and saved the identity to {}", jwt, out.toAbsolutePath());
        return out;
    }

    /**
     * Claims the {@code .json} this enrollment writes: {@link #savedFor} or, when that exists,
     * the first free {@code -2}, {@code -3}, ... An identity this mod made before is kept.
     * Each name is created empty and owner-only in one step, so two enrollments of tokens with
     * the same name never get the same file, and the one that finishes last cannot replace the
     * other's identity.
     */
    private static Path reserveOutput(Path jwt) throws IOException {
        Path out = savedFor(jwt);
        for (int i = 2; ; i++) {
            try {
                PrivateFiles.reserve(out);
                return out;
            } catch (FileAlreadyExistsException e) {
                out = dir().resolve(jsonName(base(jwt), "-" + i));
            }
        }
    }

    /** Gives back a claimed name whose enrollment failed. */
    private static void release(Path out) {
        try {
            Files.deleteIfExists(out);
        } catch (IOException e) {
            ZitiMc.LOG.warn("Could not remove the empty {}", out, e);
        }
    }

    /** Fixed words for why enrollment failed; never the exception's message, which can quote the token. */
    private static String reason(Throwable t) {
        for (Throwable c = t; c != null; c = c.getCause()) {
            if (c instanceof java.net.ConnectException || c instanceof java.net.UnknownHostException
                    || c instanceof java.net.SocketTimeoutException || c instanceof java.net.http.HttpTimeoutException) {
                return "the controller could not be reached";
            }
            if (c instanceof javax.net.ssl.SSLException) return "the controller's TLS connection failed";
            if (c == c.getCause()) break;
        }
        return "the token is not valid, or the controller refused it";
    }
}
