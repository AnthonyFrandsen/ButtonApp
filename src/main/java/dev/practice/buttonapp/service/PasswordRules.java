package dev.practice.buttonapp.service;

import dev.practice.buttonapp.error.ApiException;
import java.nio.charset.StandardCharsets;

/** 12 to 64 characters and at most 72 UTF-8 bytes (BCrypt's limit). Leading and trailing spaces are allowed. */
public final class PasswordRules {

    public static final int MIN = 12;
    public static final int MAX = 64;
    public static final int MAX_BYTES = 72;

    private PasswordRules() {}

    public static void validate(String password) {
        if (password == null) {
            throw ApiException.badRequest("Password is required");
        }
        int length = password.codePointCount(0, password.length());
        if (length < MIN) {
            throw ApiException.badRequest("Password has not enough characters");
        }
        if (length > MAX) {
            throw ApiException.badRequest("Password has too many characters");
        }
        if (password.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES) {
            throw ApiException.badRequest("Password is longer than 72 bytes in UTF-8");
        }
    }

    public static boolean fitsBcrypt(String password) {
        return password != null && password.getBytes(StandardCharsets.UTF_8).length <= MAX_BYTES;
    }
}
