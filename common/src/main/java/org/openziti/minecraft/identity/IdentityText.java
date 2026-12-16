package org.openziti.minecraft.identity;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;

import java.io.IOException;
import java.io.StringReader;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;

/** The text of an identity file: which encoding its bytes are in, and whether they are one JSON object. */
final class IdentityText {
    private IdentityText() {}

    /** One JSON object and nothing after it, parsed strictly; null when the text is anything else. */
    static JsonObject strictObject(String text) {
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

    static boolean starts(byte[] b, int... prefix) {
        if (b.length < prefix.length) return false;
        for (int i = 0; i < prefix.length; i++) {
            if ((b[i] & 0xFF) != prefix[i]) return false;
        }
        return true;
    }
}
