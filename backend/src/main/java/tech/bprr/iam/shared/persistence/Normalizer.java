package tech.bprr.iam.shared.persistence;

import java.text.Normalizer.Form;
import java.util.Locale;

/** Canonical forms used for identifier uniqueness and duplicate detection. */
public final class Normalizer {

    private Normalizer() {
    }

    public static String email(String value) {
        return value == null ? null : value.trim().toLowerCase(Locale.ROOT);
    }

    public static String phone(String value) {
        if (value == null) {
            return null;
        }
        String digits = value.replaceAll("[^0-9+]", "");
        return digits.startsWith("00") ? "+" + digits.substring(2) : digits;
    }

    public static String text(String value) {
        if (value == null) {
            return null;
        }
        String decomposed = java.text.Normalizer.normalize(value.trim(), Form.NFKD).replaceAll("\\p{M}", "");
        return decomposed.toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
    }

    public static String identifier(String type, String value) {
        return switch (type) {
            case "EMAIL" -> email(value);
            case "PHONE" -> phone(value);
            default -> value == null ? null : value.trim().toLowerCase(Locale.ROOT);
        };
    }
}
