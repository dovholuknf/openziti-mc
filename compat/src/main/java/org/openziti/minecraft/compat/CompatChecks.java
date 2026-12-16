package org.openziti.minecraft.compat;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.api.EnvType;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.Handle;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;

/**
 * Side-independent checks run by the probe once the game is up. Results collect in {@link #results} and land in
 * compat-result.txt in the game directory, one line per check, ending with "RESULT PASS" or "RESULT FAIL".
 */
final class CompatChecks {
    static final Logger LOG = LoggerFactory.getLogger("openziti-compat");
    private static final String MOD_ID = "openziti";
    /**
     * Code whose outside references are checked: the mod itself, and the SDK's Netty glue, which links against
     * whichever Netty is on the classpath (Minecraft's, when the jar does not bundle one).
     */
    private static final String[] SCAN_PREFIXES = {"org/openziti/minecraft/", "org/openziti/netty/"};

    /**
     * Third-party libraries the jar bundles, relocated under the mod's package. Their optional references (okhttp's
     * Android, Conscrypt and OpenJSSE platforms, BouncyCastle JSSE) are probed at runtime and never resolve here.
     */
    private static final String SHADOW_PREFIX = "org/openziti/minecraft/shadow/";

    /**
     * Mod code that only runs on a client (the Network screens and the client adapters). A server has none of the
     * client classes they link to. An entry ending in "/" is a package.
     */
    private static final List<String> CLIENT_ONLY_CODE = List.of(
        "org/openziti/minecraft/screens/",
        "org/openziti/minecraft/compat/Toasts",
        "org/openziti/minecraft/compat/TokenBox",
        "org/openziti/minecraft/compat/Gfx",
        "org/openziti/minecraft/compat/Cycles",
        "org/openziti/minecraft/compat/ClientUi",
        "org/openziti/minecraft/compat/Publish",
        "org/openziti/minecraft/compat/Widgets",
        "org/openziti/minecraft/compat/FileDialogs");

    /** The mod's Simple Voice Chat plugin: loaded only by Simple Voice Chat. */
    private static final String VOICECHAT_PLUGIN_CODE = "org/openziti/minecraft/voice/svc/";
    /** The mixins into Simple Voice Chat: @Pseudo, applied by VoiceMixinPlugin only when that mod is loaded. */
    private static final String VOICECHAT_MIXIN_CODE = "org/openziti/minecraft/voice/mixin/";
    /** Its client part. */
    private static final String VOICECHAT_CLIENT_CODE = "org/openziti/minecraft/voice/svc/VoiceClientHook";

    private static final Map<String, String> results = new LinkedHashMap<>();
    private static boolean failed;
    private static boolean written;

    private CompatChecks() {}

    static synchronized void record(String check, boolean pass, String detail) {
        if (!pass) failed = true;
        String line = (pass ? "PASS" : "FAIL") + (detail == null || detail.isEmpty() ? "" : " " + detail);
        results.put(check, line);
        if (pass) LOG.info("compat {}: {}", check, line);
        else LOG.error("compat {}: {}", check, line);
    }

    /** A check that could not run on this version, for a reason outside the mod. Does not fail the run. */
    static synchronized void skip(String check, String detail) {
        results.put(check, "SKIP " + detail);
        LOG.warn("compat {}: SKIP {}", check, detail);
    }

    static synchronized void writeResults() {
        if (written) return;
        written = true;
        StringBuilder sb = new StringBuilder();
        sb.append("mc ").append(System.getProperty("openziti.compat.mc", "?")).append('\n');
        sb.append("side ").append(FabricLoader.getInstance().getEnvironmentType()).append('\n');
        FabricLoader.getInstance().getModContainer(MOD_ID).ifPresent(m ->
            sb.append("jar ").append(m.getMetadata().getVersion().getFriendlyString()).append('\n'));
        results.forEach((k, v) -> sb.append("CHECK ").append(k).append(' ').append(v).append('\n'));
        sb.append("RESULT ").append(failed ? "FAIL" : "PASS").append('\n');
        Path out = FabricLoader.getInstance().getGameDir().resolve("compat-result.txt");
        try {
            Files.writeString(out, sb.toString(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            LOG.error("could not write {}", out, e);
        }
    }

    /** Ends the JVM even if a non-daemon thread (the Ziti SDK has some) would keep it alive after a normal stop. */
    static void haltSoon(int seconds) {
        Thread t = new Thread(() -> {
            try {
                Thread.sleep(seconds * 1000L);
            } catch (InterruptedException ignored) {
            }
            LOG.info("compat probe: halting JVM");
            Runtime.getRuntime().halt(failed ? 3 : 0);
        }, "openziti-compat-halt");
        t.setDaemon(true);
        t.start();
    }

    /** Runs the checks that need no game state: mixin targets, mixin audit, linkage of every outside reference. */
    static void runStaticChecks() {
        boolean client = FabricLoader.getInstance().getEnvironmentType() == EnvType.CLIENT;
        ModContainer mod = FabricLoader.getInstance().getModContainer(MOD_ID).orElse(null);
        if (mod == null) {
            record("mod-loaded", false, "openziti is not loaded");
            return;
        }
        record("mod-loaded", true, mod.getMetadata().getVersion().getFriendlyString());
        Path root = mod.getRootPaths().get(0);
        try {
            JsonObject modJson = readJson(root.resolve("fabric.mod.json"));
            Set<String> clientOnly = new HashSet<>();
            Set<String> sideMixins = new LinkedHashSet<>();
            for (JsonElement cfgName : arr(modJson, "mixins")) {
                String name = cfgName.isJsonObject() ? cfgName.getAsJsonObject().get("config").getAsString()
                    : cfgName.getAsString();
                JsonObject cfg = readJson(root.resolve(name));
                String pkg = cfg.get("package").getAsString().replace('.', '/') + "/";
                for (JsonElement e : arr(cfg, "mixins")) sideMixins.add(pkg + e.getAsString());
                for (JsonElement e : arr(cfg, "client")) {
                    clientOnly.add(pkg + e.getAsString());
                    if (client) sideMixins.add(pkg + e.getAsString());
                }
                for (JsonElement e : arr(cfg, "server")) {
                    if (!client) sideMixins.add(pkg + e.getAsString());
                }
            }
            JsonObject entry = modJson.getAsJsonObject("entrypoints");
            if (entry != null) {
                for (String side : new String[]{"client", "modmenu"}) {
                    for (JsonElement e : arr(entry, side)) {
                        String cls = e.isJsonObject() ? e.getAsJsonObject().get("value").getAsString() : e.getAsString();
                        clientOnly.add(cls.replace('.', '/'));
                    }
                }
            }
            checkMixinTargets(root, sideMixins);
            auditMixins();
            if (!client) clientOnly.addAll(CLIENT_ONLY_CODE);
            Set<String> skip = client ? new HashSet<>() : clientOnly;
            // The Simple Voice Chat plugin links to that mod's API, and only that mod loads it.
            if (!FabricLoader.getInstance().isModLoaded("voicechat")) {
                skip.add(VOICECHAT_PLUGIN_CODE);
                skip.add(VOICECHAT_MIXIN_CODE);
            }
            else if (!client) skip.add(VOICECHAT_CLIENT_CODE);
            checkLinkage(root, skip);
        } catch (Exception | LinkageError t) {
            record("static-checks", false, t.toString());
        }
    }

    private static JsonArray arr(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e != null && e.isJsonArray() ? e.getAsJsonArray() : new JsonArray();
    }

    private static JsonObject readJson(Path p) throws IOException {
        return JsonParser.parseString(Files.readString(p, StandardCharsets.UTF_8)).getAsJsonObject();
    }

    /** Loads every class this side's mixins target, so each mixin is applied now and a failure surfaces here. */
    private static void checkMixinTargets(Path root, Set<String> mixins) throws IOException {
        ClassLoader loader = CompatChecks.class.getClassLoader();
        for (String mixin : mixins) {
            byte[] bytes = Files.readAllBytes(root.resolve(mixin + ".class"));
            List<String> targets = mixinTargets(bytes);
            // A @Pseudo mixin targets another mod's class and applies only when that mod is installed.
            boolean pseudo = isPseudo(bytes);
            if (targets.isEmpty()) {
                record("mixin " + simple(mixin), false, "no @Mixin target found");
                continue;
            }
            for (String target : targets) {
                try {
                    Class.forName(target.replace('/', '.'), false, loader);
                    record("mixin " + simple(mixin), true, "applied to " + target);
                } catch (ClassNotFoundException e) {
                    record("mixin " + simple(mixin), pseudo, pseudo ? "optional target " + target + " not installed"
                        : "target " + target + ": " + rootCause(e));
                } catch (Exception | LinkageError t) {
                    record("mixin " + simple(mixin), false, "target " + target + ": " + rootCause(t));
                }
            }
        }
    }

    private static boolean isPseudo(byte[] bytes) {
        boolean[] pseudo = {false};
        new ClassReader(bytes).accept(new ClassVisitor(Opcodes.ASM9) {
            @Override
            public AnnotationVisitor visitAnnotation(String desc, boolean visible) {
                if ("Lorg/spongepowered/asm/mixin/Pseudo;".equals(desc)) pseudo[0] = true;
                return null;
            }
        }, ClassReader.SKIP_CODE);
        return pseudo[0];
    }

    private static List<String> mixinTargets(byte[] bytes) {
        List<String> targets = new ArrayList<>();
        new ClassReader(bytes).accept(new ClassVisitor(Opcodes.ASM9) {
            @Override
            public AnnotationVisitor visitAnnotation(String desc, boolean visible) {
                if (!"Lorg/spongepowered/asm/mixin/Mixin;".equals(desc)) return null;
                return new AnnotationVisitor(Opcodes.ASM9) {
                    @Override
                    public AnnotationVisitor visitArray(String name) {
                        return new AnnotationVisitor(Opcodes.ASM9) {
                            @Override
                            public void visit(String n, Object value) {
                                if (value instanceof Type type) targets.add(type.getInternalName());
                                else if (value instanceof String s) targets.add(s.replace('.', '/'));
                            }
                        };
                    }
                };
            }
        }, ClassReader.SKIP_CODE);
        return targets;
    }

    private static void auditMixins() {
        try {
            org.spongepowered.asm.mixin.MixinEnvironment.getCurrentEnvironment().audit();
            record("mixin-audit", true, null);
        } catch (Exception | LinkageError t) {
            // The whole trace: the root cause alone does not say which mixin config broke the target.
            LOG.error("compat mixin-audit failed", t);
            record("mixin-audit", false, rootCause(t));
        }
    }

    /**
     * Resolves every class, method and field the mod's own code references outside itself (Minecraft, Fabric API,
     * Cloth, ModMenu, the JDK) against what is actually loaded, so a removed or re-signatured API fails here instead of
     * as a NoSuchMethodError the first time a player reaches that code path.
     */
    private static void checkLinkage(Path root, Set<String> skipClasses) throws IOException {
        Set<String> own = new HashSet<>();
        List<Path> scan = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(root)) {
            walk.filter(p -> p.toString().endsWith(".class")).forEach(p -> {
                String name = root.relativize(p).toString().replace('\\', '/');
                name = name.substring(0, name.length() - ".class".length());
                own.add(name);
                if (scanned(name) && !skipped(name, skipClasses)) scan.add(p);
            });
        }
        Set<String> refs = new TreeSet<>();
        for (Path p : scan) collectRefs(Files.readAllBytes(p), refs);

        ClassLoader loader = CompatChecks.class.getClassLoader();
        List<String> missing = new ArrayList<>();
        int checked = 0;
        for (String ref : refs) {
            String[] parts = ref.split(" ", 4);
            String owner = parts[1];
            if (owner.startsWith("[") || own.contains(owner)) continue;
            if (owner.equals("java/lang/invoke/MethodHandle") || owner.equals("java/lang/invoke/VarHandle")) continue;
            checked++;
            try {
                Class<?> c = Class.forName(owner.replace('/', '.'), false, loader);
                boolean ok;
                try {
                    ok = switch (parts[0]) {
                        case "M" -> hasMethod(c, parts[2], parts[3], new HashSet<>());
                        case "F" -> hasField(c, parts[2], parts[3], new HashSet<>());
                        default -> true;
                    };
                } catch (Exception | LinkageError reflectFailed) {
                    // Reflection loads every type in every member signature, and Fabric refuses client-only types
                    // on a server. Fall back to reading the owner's bytecode, which loads nothing.
                    ok = parts[0].equals("C") || declaresInBytecode(loader, owner, parts[0].equals("M"), parts[2],
                        parts[3], new HashSet<>());
                }
                if (!ok) missing.add(ref);
            } catch (Exception | LinkageError t) {
                missing.add(ref + " (" + rootCause(t) + ")");
            }
        }
        if (missing.isEmpty()) {
            record("linkage", true, checked + " references resolved");
        } else {
            for (String m : missing) LOG.error("compat unresolved: {}", m);
            record("linkage", false, missing.size() + " of " + checked + " unresolved: " + String.join("; ", missing));
        }
    }

    private static boolean scanned(String name) {
        if (name.startsWith(SHADOW_PREFIX)) return false;
        for (String prefix : SCAN_PREFIXES) if (name.startsWith(prefix)) return true;
        return false;
    }

    private static boolean skipped(String name, Set<String> skipClasses) {
        for (String s : skipClasses) {
            if (s.endsWith("/") ? name.startsWith(s) : name.equals(s) || name.startsWith(s + "$")) return true;
        }
        return false;
    }

    private static void collectRefs(byte[] bytes, Set<String> refs) {
        new ClassReader(bytes).accept(new ClassVisitor(Opcodes.ASM9) {
            @Override
            public void visit(int v, int a, String name, String sig, String superName, String[] interfaces) {
                if (superName != null) refs.add("C " + superName);
                if (interfaces != null) for (String i : interfaces) refs.add("C " + i);
            }

            @Override
            public MethodVisitor visitMethod(int access, String name, String desc, String sig, String[] ex) {
                return new MethodVisitor(Opcodes.ASM9) {
                    @Override
                    public void visitMethodInsn(int op, String owner, String n, String d, boolean itf) {
                        refs.add("M " + owner + " " + n + " " + d);
                    }

                    @Override
                    public void visitFieldInsn(int op, String owner, String n, String d) {
                        refs.add("F " + owner + " " + n + " " + d);
                    }

                    @Override
                    public void visitTypeInsn(int op, String type) {
                        refs.add("C " + type);
                    }

                    @Override
                    public void visitLdcInsn(Object value) {
                        if (value instanceof Type t && t.getSort() == Type.OBJECT) refs.add("C " + t.getInternalName());
                        if (value instanceof Handle h) addHandle(h);
                    }

                    @Override
                    public void visitInvokeDynamicInsn(String n, String d, Handle bsm, Object... args) {
                        for (Object a : args) if (a instanceof Handle h) addHandle(h);
                    }

                    private void addHandle(Handle h) {
                        boolean field = h.getTag() <= Opcodes.H_PUTSTATIC;
                        refs.add((field ? "F " : "M ") + h.getOwner() + " " + h.getName() + " " + h.getDesc());
                    }
                };
            }
        }, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
    }

    private static boolean hasMethod(Class<?> c, String name, String desc, Set<Class<?>> seen) {
        if (c == null || !seen.add(c)) return false;
        if (name.equals("<init>")) {
            for (Constructor<?> k : c.getDeclaredConstructors()) {
                if (Type.getConstructorDescriptor(k).equals(desc)) return true;
            }
            return false;
        }
        for (Method m : c.getDeclaredMethods()) {
            if (m.getName().equals(name) && Type.getMethodDescriptor(m).equals(desc)) return true;
        }
        if (hasMethod(c.getSuperclass(), name, desc, seen)) return true;
        for (Class<?> i : c.getInterfaces()) if (hasMethod(i, name, desc, seen)) return true;
        // Interfaces inherit Object's public methods.
        return c.isInterface() && hasMethod(Object.class, name, desc, seen);
    }

    private static boolean hasField(Class<?> c, String name, String desc, Set<Class<?>> seen) {
        if (c == null || !seen.add(c)) return false;
        for (Field f : c.getDeclaredFields()) {
            if (f.getName().equals(name) && Type.getDescriptor(f.getType()).equals(desc)) return true;
        }
        if (hasField(c.getSuperclass(), name, desc, seen)) return true;
        for (Class<?> i : c.getInterfaces()) if (hasField(i, name, desc, seen)) return true;
        return false;
    }

    private static boolean declaresInBytecode(ClassLoader loader, String owner, boolean method, String name,
                                              String desc, Set<String> seen) throws IOException {
        if (owner == null || !seen.add(owner)) return false;
        byte[] bytes;
        try (var in = loader.getResourceAsStream(owner + ".class")) {
            if (in == null) return false;
            bytes = in.readAllBytes();
        }
        boolean[] found = {false};
        List<String> supers = new ArrayList<>();
        new ClassReader(bytes).accept(new ClassVisitor(Opcodes.ASM9) {
            @Override
            public void visit(int v, int a, String n, String sig, String superName, String[] interfaces) {
                if (superName != null) supers.add(superName);
                if (interfaces != null) supers.addAll(List.of(interfaces));
            }

            @Override
            public MethodVisitor visitMethod(int a, String n, String d, String sig, String[] ex) {
                if (method && n.equals(name) && d.equals(desc)) found[0] = true;
                return null;
            }

            @Override
            public org.objectweb.asm.FieldVisitor visitField(int a, String n, String d, String sig, Object v) {
                if (!method && n.equals(name) && d.equals(desc)) found[0] = true;
                return null;
            }
        }, ClassReader.SKIP_CODE);
        if (found[0] || name.equals("<init>")) return found[0];
        for (String s : supers) if (declaresInBytecode(loader, s, method, name, desc, seen)) return true;
        return false;
    }

    static String simple(String internalName) {
        return internalName.substring(internalName.lastIndexOf('/') + 1);
    }

    static String rootCause(Throwable t) {
        Throwable r = t;
        StringBuilder chain = new StringBuilder(t.toString());
        while (r.getCause() != null && r.getCause() != r) {
            r = r.getCause();
            chain.append(" <- ").append(r);
        }
        return chain.toString().replace('\n', ' ');
    }
}
