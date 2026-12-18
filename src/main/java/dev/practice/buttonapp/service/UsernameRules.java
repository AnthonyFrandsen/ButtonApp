package dev.practice.buttonapp.service;

import dev.practice.buttonapp.error.ApiException;
import java.text.Normalizer;
import java.util.Locale;

/** Username normalization (NFC), case-insensitive key and validation. */
public final class UsernameRules {

    public static final int MIN = 3;
    public static final int MAX = 32;

    private UsernameRules() {}

    public static String normalize(String raw) {
        return raw == null ? "" : Normalizer.normalize(raw, Normalizer.Form.NFC);
    }

    /** Case-insensitive lookup key of an already normalized username. */
    public static String key(String normalized) {
        return normalized.toLowerCase(Locale.ROOT);
    }

    /** Normalizes, validates and returns the normalized username. */
    public static String validated(String raw) {
        String u = normalize(raw);
        boolean invalid = u.codePoints().anyMatch(cp -> cp != ' ' && !Character.isLetter(cp));
        if (invalid) {
            throw ApiException.badRequest("Username contains one or more invalid characters");
        }
        if (u.startsWith(" ") || u.endsWith(" ") || u.contains("  ")) {
            throw ApiException.badRequest("Username has too many spaces");
        }
        int length = u.codePointCount(0, u.length());
        if (length > MAX) {
            throw ApiException.badRequest("Username has too many characters");
        }
        if (length < MIN) {
            throw ApiException.badRequest("Username has not enough characters");
        }
        return u;
    }
}
