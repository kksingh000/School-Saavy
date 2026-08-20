package com.schoolsaavy.platform.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.schoolsaavy.platform.domain.SchoolSetting;
import org.springframework.stereotype.Component;

/**
 * Interprets a {@link SchoolSetting}'s raw string against its declared type,
 * reproducing the Eloquent accessor/mutator pair:
 *
 * <pre>{@code
 * public function getValueAttribute($value) {
 *     if ($this->type === 'json' && is_string($value)) return json_decode($value, true);
 *     return match ($this->type) {
 *         'boolean' => (bool) $value,
 *         'integer' => (int) $value,
 *         'float'   => (float) $value,
 *         default   => $value
 *     };
 * }
 * }</pre>
 *
 * <h2>PHP cast semantics, reproduced deliberately</h2>
 * These are not intuitive from a Java standpoint, and getting them "right" instead
 * of faithful would change what stored settings mean:
 *
 * <ul>
 *   <li><b>{@code (bool) "false"} is {@code true}.</b> PHP casts any non-empty
 *       string to true, except the single-character string {@code "0"}. So a
 *       setting stored as the text {@code "false"} reads back as <em>enabled</em>.
 *       Only {@code ""}, {@code "0"} and SQL {@code NULL} are falsy.</li>
 *   <li><b>{@code (int) "abc"} is {@code 0}</b>, and {@code (int) "12abc"} is
 *       {@code 12} — PHP parses a leading numeric prefix and ignores the rest,
 *       rather than throwing.</li>
 *   <li><b>Malformed JSON yields null</b>, since {@code json_decode} returns null
 *       on failure rather than raising.</li>
 * </ul>
 *
 * <p>Each of these is covered by a test, so the intent is unmistakable if someone
 * later "fixes" one.
 */
@Component
public class SettingValueCodec {

    private final ObjectMapper objectMapper;

    public SettingValueCodec(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    /**
     * Decodes a stored value into the Java type its declared {@code type} implies.
     *
     * @return {@link String}, {@link Integer}, {@link Boolean}, {@link Double},
     *         {@link JsonNode}, or null
     */
    public Object decode(String rawValue, String type) {
        if (type == null) {
            return rawValue;
        }
        return switch (type) {
            case SchoolSetting.TYPE_JSON -> decodeJson(rawValue);
            case SchoolSetting.TYPE_BOOLEAN -> phpBool(rawValue);
            case SchoolSetting.TYPE_INTEGER -> phpInt(rawValue);
            case SchoolSetting.TYPE_FLOAT -> phpFloat(rawValue);
            // 'string', 'file_url' and anything unrecognised pass through raw.
            default -> rawValue;
        };
    }

    /**
     * Encodes an incoming value for storage.
     *
     * <p>Mirrors the mutator: only arrays and objects on a {@code json} setting are
     * serialised; everything else is written as its string form.
     */
    public String encode(Object value, String type) {
        if (value == null) {
            return null;
        }
        if (SchoolSetting.TYPE_JSON.equals(type) && !(value instanceof String)) {
            try {
                return objectMapper.writeValueAsString(value);
            } catch (JsonProcessingException e) {
                throw new IllegalArgumentException("Setting value is not serialisable as JSON", e);
            }
        }
        return String.valueOf(value);
    }

    // -------------------------------------------------------------------------
    // PHP cast emulation
    // -------------------------------------------------------------------------

    /** {@code json_decode($value, true)} — null on malformed input, never throws. */
    private JsonNode decodeJson(String raw) {
        if (raw == null) {
            return null;
        }
        try {
            return objectMapper.readTree(raw);
        } catch (JsonProcessingException e) {
            return null;
        }
    }

    /**
     * PHP's {@code (bool)} cast on a string.
     *
     * <p>Falsy strings are exactly {@code ""} and {@code "0"}. Everything else —
     * including {@code "false"}, {@code "0.0"} and {@code "null"} — is true.
     */
    static Boolean phpBool(String raw) {
        if (raw == null) {
            return false;               // (bool) null === false
        }
        return !(raw.isEmpty() || "0".equals(raw));
    }

    /**
     * PHP's {@code (int)} cast on a string: parse a leading integer, ignore the
     * rest, yield 0 when there is no leading digit.
     */
    static Integer phpInt(String raw) {
        if (raw == null) {
            return 0;
        }
        String prefix = leadingNumber(raw, false);
        if (prefix.isEmpty()) {
            return 0;
        }
        try {
            return Integer.valueOf(prefix);
        } catch (NumberFormatException e) {
            // Overflows a 32-bit int; PHP would widen to float then truncate.
            // Saturating is closer than throwing.
            return prefix.startsWith("-") ? Integer.MIN_VALUE : Integer.MAX_VALUE;
        }
    }

    /** PHP's {@code (float)} cast, with the same leading-prefix rule. */
    static Double phpFloat(String raw) {
        if (raw == null) {
            return 0.0d;
        }
        String prefix = leadingNumber(raw, true);
        if (prefix.isEmpty() || "-".equals(prefix) || "+".equals(prefix)) {
            return 0.0d;
        }
        try {
            return Double.valueOf(prefix);
        } catch (NumberFormatException e) {
            return 0.0d;
        }
    }

    /**
     * Extracts the leading numeric prefix, the way PHP's string-to-number
     * conversion does.
     *
     * @param allowDecimal whether a single {@code .} may appear (float casts only)
     */
    private static String leadingNumber(String raw, boolean allowDecimal) {
        String trimmed = raw.stripLeading();
        StringBuilder sb = new StringBuilder();
        boolean seenDot = false;

        for (int i = 0; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            if (i == 0 && (c == '-' || c == '+')) {
                sb.append(c);
            } else if (Character.isDigit(c)) {
                sb.append(c);
            } else if (allowDecimal && c == '.' && !seenDot) {
                seenDot = true;
                sb.append(c);
            } else {
                break;
            }
        }

        String result = sb.toString();
        // A lone sign is not a number.
        return result.equals("-") || result.equals("+") ? "" : result;
    }
}
