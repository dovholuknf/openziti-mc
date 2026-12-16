package org.openziti.minecraft.zrok2;

import java.security.SecureRandom;
import java.util.regex.Pattern;

/**
 * Share names for zrok2 mode. Every share the mod hosts is {@link #PREFIX} plus a name, so
 * the mod's shares stand out in zrok2. The config holds only the name.
 */
public final class Zrok2Tokens {

    /** zrok2 allows no underscore in a share token, so the prefix ends in a dash. */
    public static final String PREFIX = "ozmc-";

    /** zrok2's share token rule (util.IsValidShareToken in the zrok repo: ^[a-z0-9-]{3,32}$). */
    public static final int MIN_TOKEN = 3;
    public static final int MAX_TOKEN = 32;
    private static final Pattern VALID_TOKEN = Pattern.compile("^[a-z0-9-]{" + MIN_TOKEN + "," + MAX_TOKEN + "}$");

    /** The rule as a sentence, for a message about a bad share token. */
    public static final String TOKEN_RULE = MIN_TOKEN + " to " + MAX_TOKEN + " lowercase letters, digits and dashes";

    /** Longest name that still fits after the prefix. */
    public static final int MAX_NAME = MAX_TOKEN - PREFIX.length();

    private static final Pattern VALID_NAME = Pattern.compile("^[a-z0-9-]{1," + MAX_NAME + "}$");

    /** No vowels, so a random name never spells a word that zrok2's profanity check rejects. */
    private static final String ALPHABET = "bcdfghjkmnpqrstvwxz23456789";
    private static final int RANDOM_LENGTH = 8;
    private static final SecureRandom RANDOM = new SecureRandom();

    private Zrok2Tokens() {}

    /** A random name such as {@code k7xq2m9d}; its share token is {@code ozmc-k7xq2m9d}. */
    public static String randomName() {
        StringBuilder sb = new StringBuilder(RANDOM_LENGTH);
        for (int i = 0; i < RANDOM_LENGTH; i++) {
            sb.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
        }
        return sb.toString();
    }

    /** The name without the prefix, for a value someone typed with or without it. */
    public static String name(String value) {
        String v = value == null ? "" : value.trim();
        return v.startsWith(PREFIX) ? v.substring(PREFIX.length()) : v;
    }

    /** The share token for {@code name}: {@code my-world} becomes {@code ozmc-my-world}. */
    public static String token(String name) {
        return PREFIX + name(name);
    }

    /**
     * What a screen records when the player agrees to delete and remake {@code token} to switch
     * it to {@code open}. Hosting remakes a share only when this matches the share and the mode
     * it is asked for, so a yes never carries over to another share or the other mode.
     */
    public static String remakeKey(String token, boolean open) {
        return token + "#" + (open ? "open" : "closed");
    }

    /** True when {@code token} is a whole share token zrok2 accepts, prefix included. */
    public static boolean isToken(String token) {
        return token != null && VALID_TOKEN.matcher(token).matches();
    }

    /** Null when {@code value} is a usable name, otherwise why not. Blank is fine: hosting makes one up. */
    public static String problem(String value) {
        String n = name(value);
        if (n.isEmpty()) return null;
        if (VALID_NAME.matcher(n).matches()) return null;
        return "Use up to " + MAX_NAME + " lowercase letters, digits, or dashes";
    }
}
