package org.booklore.tsundoku.integration;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;

/**
 * Integration tokens: {@code tsk_} plus 32 random bytes, base64url. Only the SHA-256 is stored, so a
 * copy of the database does not let anyone in. A plain hash (no salt, no slow hash) is enough: the
 * token is random and long, not a password a person chose.
 */
public final class IntegrationTokens {

    static final String PREFIX = "tsk_";
    private static final SecureRandom RANDOM = new SecureRandom();

    private IntegrationTokens() {
    }

    public static String newToken() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    public static String hash(String token) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is missing from this JVM", e);
        }
    }

    public static String hint(String token) {
        return token.substring(Math.max(0, token.length() - 4));
    }

    /** Cheap check before touching the database: right prefix and length, base64url characters. */
    public static boolean looksValid(String token) {
        return token != null && token.length() == PREFIX.length() + 43 && token.startsWith(PREFIX)
                && token.substring(PREFIX.length()).chars().allMatch(c ->
                Character.isLetterOrDigit(c) && c < 128 || c == '-' || c == '_');
    }
}
