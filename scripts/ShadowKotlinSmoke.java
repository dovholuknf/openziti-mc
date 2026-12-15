// Checks that the libraries bundled in an openziti-mc shadow jar still work after relocation: jackson's KotlinModule
// (kotlin-reflect) on SDK data classes, kotlin-reflect on a Java class, coroutines, jjwt, BouncyCastle, okhttp and
// libsodium. Also lists any third-party class left at its own name. No Minecraft, no network.
//
//   java -cp <openziti-mc shadow jar> scripts/ShadowKotlinSmoke.java [relocation prefix]
//
// The prefix is where bundled packages were moved: org.openziti.minecraft.shadow by default, "" for a jar without
// relocation. kotlin itself stays at its own name. A 26.x jar has no JNA (it uses the game's), so the libsodium check
// is skipped there.

import java.io.InputStream;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.Provider;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.ServiceLoader;
import java.util.TreeSet;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

public class ShadowKotlinSmoke {
    static String prefix;
    static final List<String> failures = new ArrayList<>();
    static final ClassLoader CL = ShadowKotlinSmoke.class.getClassLoader();

    // Class packages that may stay at their own names (see the shadowJar block in gradle/mc-module.gradle).
    static final String[] LEFT_ALONE = {"org/openziti/", "kotlin/", "com/sun/jna/", "org/slf4j/", "META-INF/",
        "module-info"};

    static Class<?> c(String name) throws ClassNotFoundException {
        return Class.forName(prefix + name);
    }

    // kotlin (stdlib and kotlin-reflect) is not relocated; see gradle/mc-module.gradle.
    static Class<?> k(String name) throws ClassNotFoundException {
        return Class.forName(name);
    }

    static boolean present(String name) {
        return CL.getResource(name.replace('.', '/') + ".class") != null;
    }

    static Object jsonMapper() throws Exception {
        return c("com.fasterxml.jackson.module.kotlin.ExtensionsKt").getMethod("jacksonObjectMapper").invoke(null);
    }

    static Object readValue(Object mapper, String json, Class<?> type) throws Exception {
        return mapper.getClass().getMethod("readValue", String.class, Class.class).invoke(mapper, json, type);
    }

    public static void main(String[] args) throws Exception {
        prefix = args.length > 0 ? args[0] : "org.openziti.minecraft.shadow";
        if (!prefix.isEmpty() && !prefix.endsWith(".")) prefix += ".";
        String prefixPath = prefix.replace('.', '/');

        check("jar: no third-party class left at its own name", () -> {
            if (prefix.isEmpty()) return "skipped, no prefix";
            Path jar = Path.of(Class.forName("org.openziti.api.InterceptConfig")
                .getProtectionDomain().getCodeSource().getLocation().toURI());
            TreeSet<String> stray = new TreeSet<>();
            try (ZipFile z = new ZipFile(jar.toFile())) {
                for (ZipEntry e : java.util.Collections.list(z.entries())) {
                    String n = e.getName();
                    if (!n.endsWith(".class") || n.startsWith(prefixPath)) continue;
                    boolean ok = false;
                    for (String keep : LEFT_ALONE) ok |= n.startsWith(keep);
                    if (!ok) {
                        String[] parts = n.split("/");
                        stray.add(parts.length > 2 ? parts[0] + "/" + parts[1] : parts[0]);
                    }
                }
            }
            if (!stray.isEmpty()) throw new IllegalStateException("unrelocated: " + stray);
            return jar.getFileName().toString();
        });

        check("kotlin builtins at kotlin/", () -> {
            if (CL.getResource("kotlin/kotlin.kotlin_builtins") == null)
                throw new IllegalStateException("kotlin/kotlin.kotlin_builtins missing");
            return null;
        });

        check("IdentityConfig through the SDK's jackson KotlinModule (SDK 0.36 only)", () -> {
            if (!present("org.openziti.IdentityConfig")) return "skipped, older SDK";
            Class<?> ic = Class.forName("org.openziti.IdentityConfig");
            Object mapper = ic.getMethod("access$getJsonMapper$cp").invoke(null);
            String json = "{\"ztAPI\":\"https://ctrl.example:1280\","
                + "\"id\":{\"key\":\"pem:k\",\"cert\":\"pem:c\",\"ca\":\"pem:a\"}}";
            Object v = readValue(mapper, json, ic);
            String out = (String) mapper.getClass().getMethod("writeValueAsString", Object.class).invoke(mapper, v);
            if (!out.contains("ctrl.example")) throw new IllegalStateException("unexpected " + out);
            return v.toString();
        });

        check("InterceptConfig through jackson KotlinModule", () -> {
            // SDK 0.28 names the protocol TCP, 0.36 tcp.
            String json = "{\"protocols\":[\"%s\"],\"addresses\":[\"mc.ziti\"],"
                + "\"portRanges\":[{\"low\":25565,\"high\":25565}]}";
            Class<?> type = Class.forName("org.openziti.api.InterceptConfig");
            try {
                return readValue(jsonMapper(), String.format(json, "tcp"), type).toString();
            } catch (java.lang.reflect.InvocationTargetException e) {
                return readValue(jsonMapper(), String.format(json, "TCP"), type).toString();
            }
        });

        check("kotlin-reflect memberFunctions of a Java class (Controller does this)", () -> {
            Class<?> envelope = Class.forName("org.openziti.edge.model.ListServicesEnvelope");
            Object kclass = k("kotlin.jvm.internal.Reflection")
                .getMethod("getOrCreateKotlinClass", Class.class).invoke(null, envelope);
            Collection<?> fns = (Collection<?>) k("kotlin.reflect.full.KClasses")
                .getMethod("getMemberFunctions", k("kotlin.reflect.KClass")).invoke(null, kclass);
            Method name = k("kotlin.reflect.KCallable").getMethod("getName");
            Method rt = k("kotlin.reflect.KCallable").getMethod("getReturnType");
            for (Object f : fns) {
                if ("getMeta".equals(name.invoke(f))) return "getMeta: " + rt.invoke(f);
            }
            throw new IllegalStateException("getMeta not found among " + fns.size());
        });

        check("kotlin-reflect memberProperties of an SDK data class", () -> {
            Object kclass = k("kotlin.jvm.internal.Reflection").getMethod("getOrCreateKotlinClass", Class.class)
                .invoke(null, Class.forName("org.openziti.api.InterceptConfig"));
            Collection<?> props = (Collection<?>) k("kotlin.reflect.full.KClasses")
                .getMethod("getMemberProperties", k("kotlin.reflect.KClass")).invoke(null, kclass);
            Method rt = k("kotlin.reflect.KCallable").getMethod("getReturnType");
            StringBuilder sb = new StringBuilder();
            for (Object p : props) sb.append(p).append(" -> ").append(rt.invoke(p)).append("; ");
            return sb.toString();
        });

        check("coroutines runBlocking on Dispatchers.Default", () -> {
            Object dflt = c("kotlinx.coroutines.Dispatchers").getMethod("getDefault").invoke(null);
            Class<?> fn2 = k("kotlin.jvm.functions.Function2");
            Object block = java.lang.reflect.Proxy.newProxyInstance(fn2.getClassLoader(), new Class<?>[]{fn2},
                (proxy, m, a) -> switch (m.getName()) {
                    case "invoke" -> "ran on " + Thread.currentThread().getName();
                    case "toString" -> "smoke-block";
                    case "hashCode" -> 0;
                    case "equals" -> proxy == a[0];
                    default -> null;
                });
            return c("kotlinx.coroutines.BuildersKt")
                .getMethod("runBlocking", k("kotlin.coroutines.CoroutineContext"), fn2).invoke(null, dflt, block);
        });

        check("coroutines service files", () -> {
            int n = 0;
            for (Object o : ServiceLoader.load(c("kotlinx.coroutines.CoroutineExceptionHandler"))) n++;
            return "CoroutineExceptionHandler providers=" + n;
        });

        check("jjwt builds a token (impl classes and serializer found by name)", () -> {
            Object b = c("io.jsonwebtoken.Jwts").getMethod("builder").invoke(null);
            Class<?> jb = c("io.jsonwebtoken.JwtBuilder");
            b = jb.getMethod("setSubject", String.class).invoke(b, "smoke");
            return jb.getMethod("compact").invoke(b);
        });

        check("BouncyCastle provider algorithms and X500Name", () -> {
            Provider bc = (Provider) c("org.bouncycastle.jce.provider.BouncyCastleProvider")
                .getConstructor().newInstance();
            byte[] d = MessageDigest.getInstance("SHA-256", bc).digest(new byte[]{1});
            Object name = c("org.bouncycastle.asn1.x500.X500Name").getConstructor(String.class)
                .newInstance("CN=smoke");
            return bc.getName() + " SHA-256 " + d.length + " bytes, " + name;
        });

        check("okhttp client", () -> c("okhttp3.OkHttpClient").getConstructor().newInstance().toString());

        check("libsodium through lazysodium (jars that bundle JNA)", () -> {
            if (!present("com.sun.jna.Native")) return "skipped, no JNA in this jar";
            String res = (String) c("com.goterl.lazysodium.utils.LibraryLoader")
                .getMethod("getSodiumPathInResources").invoke(null);
            Path lib = Files.createTempDirectory("ozmc-smoke").resolve(Path.of(res).getFileName().toString());
            try (InputStream in = CL.getResourceAsStream(res)) {
                if (in == null) throw new IllegalStateException(res + " not in the jar");
                Files.copy(in, lib, StandardCopyOption.REPLACE_EXISTING);
            }
            Object sodium = c("com.goterl.lazysodium.SodiumJava").getConstructor(String.class)
                .newInstance(lib.toString());
            Object lazy = c("com.goterl.lazysodium.LazySodiumJava")
                .getConstructor(c("com.goterl.lazysodium.SodiumJava")).newInstance(sodium);
            Object kp = lazy.getClass().getMethod("cryptoBoxKeypair").invoke(lazy);
            return res + " -> keypair " + kp.getClass().getSimpleName();
        });

        System.out.println(failures.isEmpty() ? "SMOKE PASS" : "SMOKE FAIL: " + failures);
        System.exit(failures.isEmpty() ? 0 : 1);
    }

    interface Step { Object run() throws Exception; }

    static void check(String what, Step step) {
        try {
            Object r = step.run();
            System.out.println("ok   " + what + (r == null ? "" : ": " + r));
        } catch (Throwable t) {
            Throwable c = t instanceof java.lang.reflect.InvocationTargetException && t.getCause() != null
                ? t.getCause() : t;
            System.out.println("FAIL " + what + ": " + c);
            c.printStackTrace(System.out);
            failures.add(what);
        }
    }
}
