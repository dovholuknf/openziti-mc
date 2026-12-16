package org.openziti.minecraft.zrok2;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.List;

/**
 * GET /overview, read once: the account's environments with their shares and frontends (accesses). Missing or
 * mistyped parts read as empty, false or "".
 */
record Overview(boolean accountLimited, List<Env> environments) {

    record Env(String zId, boolean limited, List<Share> shares, List<Frontend> frontends) {}

    record Share(String token, String target, boolean limited) {}

    record Frontend(String token, String shareToken, String bindAddress) {}

    static Overview parse(JsonObject json) {
        List<Env> envs = new ArrayList<>();
        for (JsonObject er : objects(json, "environments")) {
            JsonObject environment = er.has("environment") && er.get("environment").isJsonObject()
                ? er.getAsJsonObject("environment") : new JsonObject();
            List<Share> shares = new ArrayList<>();
            for (JsonObject sh : objects(er, "shares")) {
                shares.add(new Share(Zrok2Environment.string(sh, "shareToken"), Zrok2Environment.string(sh, "target"),
                    flag(sh, "limited")));
            }
            List<Frontend> frontends = new ArrayList<>();
            for (JsonObject fe : objects(er, "frontends")) {
                frontends.add(new Frontend(Zrok2Environment.string(fe, "frontendToken"),
                    Zrok2Environment.string(fe, "shareToken"), Zrok2Environment.string(fe, "bindAddress")));
            }
            envs.add(new Env(Zrok2Environment.string(environment, "zId"), flag(er, "limited"), shares, frontends));
        }
        return new Overview(flag(json, "accountLimited"), envs);
    }

    /** The environment with this id, or null. */
    Env environment(String zId) {
        for (Env e : environments) if (e.zId().equals(zId)) return e;
        return null;
    }

    /** True when the account, an environment or a share reports a limit. */
    boolean anyLimited() {
        if (accountLimited) return true;
        for (Env e : environments) {
            if (e.limited()) return true;
            for (Share s : e.shares()) if (s.limited()) return true;
        }
        return false;
    }

    java.util.Set<String> environmentIds() {
        java.util.Set<String> out = new java.util.HashSet<>();
        for (Env e : environments) out.add(e.zId());
        return out;
    }

    java.util.Set<String> frontendTokens() {
        java.util.Set<String> out = new java.util.HashSet<>();
        for (Env e : environments) for (Frontend f : e.frontends()) out.add(f.token());
        return out;
    }

    private static List<JsonObject> objects(JsonObject o, String key) {
        List<JsonObject> out = new ArrayList<>();
        if (!o.has(key) || !o.get(key).isJsonArray()) return out;
        JsonArray a = o.getAsJsonArray(key);
        for (JsonElement e : a) if (e.isJsonObject()) out.add(e.getAsJsonObject());
        return out;
    }

    private static boolean flag(JsonObject o, String key) {
        return o.has(key) && o.get(key).isJsonPrimitive() && o.get(key).getAsBoolean();
    }
}
