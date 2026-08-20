package com.schoolsaavy.academics.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pins admission-number formatting and sequence extraction.
 *
 * <p>These decide what identifier ends up on a student record, so drift here is
 * both silent and permanent.
 */
class AdmissionNumberServiceTest {

    @Nested
    @DisplayName("Zero padding")
    class Padding {

        @ParameterizedTest(name = "pad({0}, {1}) = \"{2}\"")
        @CsvSource({
                "1,      4, 0001",
                "42,     4, 0042",
                "1234,   4, 1234",
                "7,      1, 7",
                "0,      3, 000",
        })
        void pads(int value, int length, String expected) {
            assertThat(AdmissionNumberService.pad(value, length)).isEqualTo(expected);
        }

        @Test
        @DisplayName("a number wider than the pad length is never truncated")
        void neverTruncates() {
            // str_pad() only ever adds characters; it will not shorten the input.
            assertThat(AdmissionNumberService.pad(123456, 4)).isEqualTo("123456");
        }
    }

    @Nested
    @DisplayName("Sequence extraction")
    class Extraction {

        @ParameterizedTest(name = "\"{0}\" prefix=\"{1}\" year=\"{2}\" -> {3}")
        @CsvSource({
                // plain sequential
                "0042,          '',     '',     42",
                // prefix stripped
                "SCH0042,       SCH,    '',     42",
                // prefix + 4-digit year
                "SCH20260042,   SCH,    2026,   42",
                // prefix + 2-digit year
                "SCH260042,     SCH,    26,     42",
                // year only, no prefix
                "20260042,      '',     2026,   42",
                // leading zeros collapse to the integer value
                "0000000042,    '',     '',     42",
        })
        void extracts(String number, String prefix, String year, int expected) {
            assertThat(AdmissionNumberService.extractSequence(number, prefix, year))
                    .isEqualTo(expected);
        }

        @Test
        @DisplayName("returns 0 when the remainder is not purely numeric")
        void nonNumericIsZero() {
            // Mirrors PHP's is_numeric() guard: anything else contributes nothing
            // to the running maximum rather than raising.
            assertThat(AdmissionNumberService.extractSequence("ABC-42", "", "")).isZero();
            assertThat(AdmissionNumberService.extractSequence("42A", "", "")).isZero();
            assertThat(AdmissionNumberService.extractSequence("", "", "")).isZero();
        }

        @Test
        @DisplayName("a prefix that does not match is left in place, so extraction yields 0")
        void unmatchedPrefixIsNotStripped() {
            // str_starts_with() guards the strip, so a number issued under an older
            // prefix simply does not contribute to the sequence.
            assertThat(AdmissionNumberService.extractSequence("OLD0042", "NEW", "")).isZero();
        }

        @Test
        @DisplayName("a null number is 0, not an exception")
        void nullIsZero() {
            assertThat(AdmissionNumberService.extractSequence(null, "SCH", "")).isZero();
        }

        @Test
        @DisplayName("an over-long numeric remainder degrades to 0 rather than throwing")
        void overflowIsZero() {
            // PHP would silently overflow to a float here; returning 0 keeps the
            // value out of the maximum instead of corrupting it.
            assertThat(AdmissionNumberService.extractSequence("99999999999999999999", "", ""))
                    .isZero();
        }
    }

    @Nested
    @DisplayName("Year segment")
    class YearSegment {

        private static final LocalDate DATE = LocalDate.of(2026, 8, 18);

        @Test
        @DisplayName("omitted entirely when include_year is off")
        void omittedWhenDisabled() {
            var s = new AdmissionNumberService.Settings("SCH", "sequential", 1, false, "YYYY", 4);

            assertThat(s.yearSegment(DATE)).isEmpty();
        }

        @Test
        @DisplayName("YYYY yields the full year")
        void fourDigit() {
            var s = new AdmissionNumberService.Settings("SCH", "sequential", 1, true, "YYYY", 4);

            assertThat(s.yearSegment(DATE)).isEqualTo("2026");
        }

        @Test
        @DisplayName("YY yields the last two digits")
        void twoDigit() {
            var s = new AdmissionNumberService.Settings("SCH", "sequential", 1, true, "YY", 4);

            assertThat(s.yearSegment(DATE)).isEqualTo("26");
        }

        @Test
        @DisplayName("an unrecognised year format falls back to four digits")
        void unknownFormatFallsBack() {
            // The source tests only for 'YY' and treats everything else as 'Y'.
            var s = new AdmissionNumberService.Settings("SCH", "sequential", 1, true, "nonsense", 4);

            assertThat(s.yearSegment(DATE)).isEqualTo("2026");
        }
    }
}
