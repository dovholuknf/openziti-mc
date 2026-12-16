package org.openziti.minecraft.identity;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.openziti.Ziti;
import org.openziti.ZitiContext;

import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.security.Key;
import java.security.KeyStore;
import java.security.cert.Certificate;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.List;

/**
 * Enrolls a one-time token and returns the identity as the standard OpenZiti identity JSON.
 *
 * <p>The SDKs differ. 0.29 and later have {@code Ziti.createEnrollment}, and their
 * {@link Ziti#enroll(KeyStore, byte[], String)} only throws "not implemented". 0.28.1, the
 * last that runs on Java 17 (Minecraft 1.20 to 1.20.4), has only the key store one. The
 * same source builds against both, so the newer call is looked up at run time.
 */
public final class ZitiEnroll {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    private ZitiEnroll() {}

    public static String enroll(String jwt) throws EnrollException {
        try {
            return enrollWithSdk(jwt);
        } catch (Exception | LinkageError e) {
            throw new EnrollException("enrollment failed", e);
        }
    }

    private static String enrollWithSdk(String jwt) throws Exception {
        Method create;
        try {
            create = Ziti.class.getMethod("createEnrollment", String.class);
        } catch (NoSuchMethodException e) {
            return enrollIntoKeyStore(jwt);
        }
        // SDK 0.29+: Enrollment.enroll() gives an IdentityConfig that writes the JSON itself.
        try {
            Object enrollment = create.invoke(null, jwt);
            Object identity = Class.forName("org.openziti.Enrollment").getMethod("enroll").invoke(enrollment);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            Class.forName("org.openziti.IdentityConfig").getMethod("store", OutputStream.class).invoke(identity, out);
            return out.toString(StandardCharsets.UTF_8);
        } catch (InvocationTargetException e) {
            throw e.getCause() instanceof Exception ex ? ex : e;
        }
    }

    /** SDK 0.28.1: enroll into a key store, then write the key, certificate and CA bundle as PEM. */
    private static String enrollIntoKeyStore(String jwt) throws Exception {
        String ztApi = issuer(jwt);
        KeyStore ks = KeyStore.getInstance("PKCS12");
        ks.load(null, null);
        // enroll() also starts a context for the new identity; the mod opens its own later. Held
        // under the lock FileIdentityProvider takes to find the context it adds.
        synchronized (FileIdentityProvider.SDK_LOCK) {
            ZitiContext ctx = Ziti.enroll(ks, jwt.getBytes(StandardCharsets.UTF_8), "openziti-mc");
            if (ctx != null) Ziti.removeContext(ctx);
        }

        Key key = null;
        Certificate cert = null;
        List<Certificate> cas = new ArrayList<>();
        for (String alias : Collections.list(ks.aliases())) {
            if (ks.isKeyEntry(alias)) {
                key = key(ks, alias);
                Certificate[] chain = ks.getCertificateChain(alias);
                if (chain != null && chain.length > 0) cert = chain[0];
            } else if (ks.isCertificateEntry(alias)) {
                cas.add(ks.getCertificate(alias));
            }
        }
        if (key == null || cert == null) throw new IllegalStateException("enrollment returned no key or certificate");
        if (cas.isEmpty()) throw new IllegalStateException("enrollment returned no CA certificates");

        StringBuilder ca = new StringBuilder();
        for (Certificate c : cas) ca.append(pem("CERTIFICATE", c.getEncoded()));
        JsonObject id = new JsonObject();
        id.addProperty("key", "pem:" + pem("PRIVATE KEY", key.getEncoded()));
        id.addProperty("cert", "pem:" + pem("CERTIFICATE", cert.getEncoded()));
        id.addProperty("ca", "pem:" + ca);
        JsonObject out = new JsonObject();
        out.addProperty("ztAPI", ztApi);
        out.add("id", id);
        return GSON.toJson(out) + "\n";
    }

    private static Key key(KeyStore ks, String alias) throws Exception {
        try {
            return ks.getKey(alias, new char[0]);
        } catch (java.security.UnrecoverableKeyException e) {
            return ks.getKey(alias, null);
        }
    }

    /** The controller URL: the token's {@code iss} claim. */
    static String issuer(String jwt) {
        String[] parts = jwt.trim().split("\\.");
        if (parts.length < 2) throw new IllegalArgumentException("not an enrollment token (.jwt)");
        String payload = new String(Base64.getUrlDecoder().decode(pad(parts[1])), StandardCharsets.UTF_8);
        JsonElement iss;
        try {
            iss = JsonParser.parseString(payload).getAsJsonObject().get("iss");
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("not an enrollment token (.jwt)", e);
        }
        if (iss == null || !iss.isJsonPrimitive()) {
            throw new IllegalArgumentException("enrollment token has no controller address (iss)");
        }
        return iss.getAsString();
    }

    private static String pad(String b64) {
        int r = b64.length() % 4;
        return r == 0 ? b64 : b64 + "====".substring(r);
    }

    private static String pem(String type, byte[] der) {
        String body = Base64.getMimeEncoder(64, "\n".getBytes(StandardCharsets.US_ASCII)).encodeToString(der);
        return "-----BEGIN " + type + "-----\n" + body + "\n-----END " + type + "-----\n";
    }
}
