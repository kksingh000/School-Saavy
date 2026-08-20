package com.schoolsaavy.platform.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.schoolsaavy.platform.domain.SchoolSetting;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pins PHP's cast semantics for {@code school_settings} values.
 *
 * <p>Several of these assertions look wrong to a Java reader — that is the point.
 * The stored data was written under PHP's rules, so reading it under Java's would
 * silently change what existing settings mean.
 */
class SettingValueCodecTest {

    private final SettingValueCodec codec = new SettingValueCodec(new ObjectMapper());

    @Nested
    @DisplayName("boolean casts")
    class Booleans {

        @ParameterizedTest(name = "(bool) \"{0}\" -> {1}")
        @CsvSource({
                "'',      false",   // empty string is the only falsy non-"0" string
                "0,       false",
                "1,       true",
                "true,    true",
                "false,   true",    // !! non-empty string -> true
                "FALSE,   true",
                "no,      true",
                "off,     true",
                "null,    true",
                "0.0,     true",    // only the single character "0" is falsy
                "00,      true",
                "' ',     true",    // a space is non-empty
        })
        @DisplayName("only \"\" and \"0\" are falsy — \"false\" reads back as TRUE")
        void phpTruthiness(String raw, boolean expected) {
            assertThat(codec.decode(raw, SchoolSetting.TYPE_BOOLEAN)).isEqualTo(expected);
        }

        @Test
        @DisplayName("a NULL column is false")
        void nullIsFalse() {
            assertThat(codec.decode(null, SchoolSetting.TYPE_BOOLEAN)).isEqualTo(false);
        }
    }

    @Nested
    @DisplayName("integer casts")
    class Integers {

        @ParameterizedTest(name = "(int) \"{0}\" -> {1}")
        @CsvSource({
                "42,      42",
                "-7,      -7",
                "0,       0",
                "'',      0",
                "abc,     0",       // no leading digits -> 0, not an error
                "12abc,   12",      // leading numeric prefix wins
                "3.9,     3",       // stops at the '.', so truncation not rounding
                "' 8',    8",       // leading whitespace is skipped
                "'-',     0",       // a lone sign is not a number
        })
        @DisplayName("parses a leading numeric prefix, yielding 0 when there is none")
        void phpIntCast(String raw, int expected) {
            assertThat(codec.decode(raw, SchoolSetting.TYPE_INTEGER)).isEqualTo(expected);
        }
    }

    @Nested
    @DisplayName("float casts")
    class Floats {

        @ParameterizedTest(name = "(float) \"{0}\" -> {1}")
        @CsvSource({
                "3.14,    3.14",
                "-2.5,    -2.5",
                "10,      10.0",
                "'',      0.0",
                "abc,     0.0",
                "1.5kg,   1.5",
                "1.2.3,   1.2",     // only the first decimal point is consumed
        })
        void phpFloatCast(String raw, double expected) {
            assertThat((Double) codec.decode(raw, SchoolSetting.TYPE_FLOAT))
                    .isEqualTo(expected);
        }
    }

    @Nested
    @DisplayName("json handling")
    class Json {

        @Test
        @DisplayName("decodes a stored JSON object")
        void decodesObject() {
            var decoded = codec.decode("{\"a\":1,\"b\":[2,3]}", SchoolSetting.TYPE_JSON);

            assertThat(decoded).isNotNull();
            assertThat(decoded.toString()).isEqualTo("{\"a\":1,\"b\":[2,3]}");
        }

        @Test
        @DisplayName("malformed JSON decodes to null rather than throwing")
        void malformedIsNull() {
            // json_decode() returns null on failure; it does not raise.
            assertThat(codec.decode("{not json", SchoolSetting.TYPE_JSON)).isNull();
        }

        @Test
        @DisplayName("encodes maps and lists, but passes strings through untouched")
        void encoding() {
            assertThat(codec.encode(Map.of("k", "v"), SchoolSetting.TYPE_JSON))
                    .isEqualTo("{\"k\":\"v\"}");
            assertThat(codec.encode(List.of(1, 2), SchoolSetting.TYPE_JSON))
                    .isEqualTo("[1,2]");

            // The mutator only encodes arrays/objects — a string is stored as-is,
            // so a pre-serialised value is not double-encoded.
            assertThat(codec.encode("{\"already\":\"json\"}", SchoolSetting.TYPE_JSON))
                    .isEqualTo("{\"already\":\"json\"}");
        }
    }

    @Nested
    @DisplayName("pass-through types")
    class PassThrough {

        @Test
        @DisplayName("string, file_url and unknown types return the raw value")
        void rawTypes() {
            assertThat(codec.decode("hello", SchoolSetting.TYPE_STRING)).isEqualTo("hello");
            assertThat(codec.decode("https://x/y.png", SchoolSetting.TYPE_FILE_URL))
                    .isEqualTo("https://x/y.png");
            assertThat(codec.decode("raw", "something-unrecognised")).isEqualTo("raw");
            assertThat(codec.decode("raw", null)).isEqualTo("raw");
        }

        @Test
        @DisplayName("encoding a null value yields null, not the string \"null\"")
        void nullEncoding() {
            assertThat(codec.encode(null, SchoolSetting.TYPE_STRING)).isNull();
        }
    }
}
