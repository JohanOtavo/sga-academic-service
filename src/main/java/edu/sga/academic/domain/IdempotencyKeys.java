package edu.sga.academic.domain;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.regex.Pattern;

/**
 * Forma de las claves de idempotencia y huella de la petición. Es una regla, no transporte:
 * define qué clave se acepta y cuándo dos peticiones cuentan como la misma.
 */
public final class IdempotencyKeys {
    private static final Pattern VALID_KEY = Pattern.compile("[A-Za-z0-9._:-]{8,128}");

    private IdempotencyKeys() {}

    public static boolean isValidKey(String key) {
        return key != null && VALID_KEY.matcher(key).matches();
    }

    public static String requestHash(String operation, String... values) {
        return sha256(operation + ":" + String.join(":", values));
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 no está disponible.", exception);
        }
    }
}
