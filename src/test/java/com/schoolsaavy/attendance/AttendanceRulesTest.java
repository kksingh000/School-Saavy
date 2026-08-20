package com.schoolsaavy.attendance;

import com.schoolsaavy.attendance.domain.AttendanceStatus;
import com.schoolsaavy.attendance.service.AttendanceService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pins the two rules that decide what attendance <em>means</em>: which statuses
 * count as attended, and how the percentage is computed.
 *
 * <p>Both feed the low-attendance sweep and the promotion engine, so a change here
 * silently changes who gets flagged and who gets promoted.
 */
class AttendanceRulesTest {

    @Nested
    @DisplayName("Which statuses count as attended")
    class CountsAsPresent {

        @ParameterizedTest(name = "{0} counts as attended")
        @EnumSource(value = AttendanceStatus.class, names = {"PRESENT", "LATE"})
        @DisplayName("present and late count toward the percentage")
        void attended(AttendanceStatus status) {
            assertThat(status.countsAsPresent()).isTrue();
        }

        @ParameterizedTest(name = "{0} does NOT count as attended")
        @EnumSource(value = AttendanceStatus.class, names = {"ABSENT", "EXCUSED", "LEAVE"})
        @DisplayName("excused and leave count AGAINST the percentage, like absent")
        void notAttended(AttendanceStatus status) {
            // Worth pinning explicitly: an authorised absence still lowers the
            // student's attendance percentage. That is how the source's low-
            // attendance check and promotion criteria both read it, but it is not
            // the intuitive reading of "excused".
            assertThat(status.countsAsPresent()).isFalse();
        }
    }

    @Nested
    @DisplayName("Which statuses notify a parent")
    class Notifiable {

        @ParameterizedTest(name = "{0} notifies")
        @EnumSource(value = AttendanceStatus.class, names = {"ABSENT", "LATE"})
        void notifies(AttendanceStatus status) {
            assertThat(status.isNotifiable()).isTrue();
        }

        @ParameterizedTest(name = "{0} is silent")
        @EnumSource(value = AttendanceStatus.class, names = {"PRESENT", "EXCUSED", "LEAVE"})
        @DisplayName("present, excused and leave are recorded without notifying")
        void silent(AttendanceStatus status) {
            assertThat(status.isNotifiable()).isFalse();
        }
    }

    @Nested
    @DisplayName("Percentage arithmetic")
    class Percentage {

        @ParameterizedTest(name = "{0}/{1} -> {2}%")
        @CsvSource({
                "20, 20, 100.00",
                "15, 20,  75.00",
                "14, 20,  70.00",
                " 0, 20,   0.00",
                " 1,  3,  33.33",   // rounds half-up at two places
                " 2,  3,  66.67",
        })
        void computes(long attended, long total, String expected) {
            assertThat(AttendanceService.percentage(attended, total))
                    .isEqualByComparingTo(new BigDecimal(expected));
        }

        @Test
        @DisplayName("no records yields 0.00, not a divide-by-zero")
        void zeroTotal() {
            assertThat(AttendanceService.percentage(0, 0))
                    .isEqualByComparingTo(BigDecimal.ZERO);
        }

        @Test
        @DisplayName("always scaled to two places, so the JSON shape is stable")
        void alwaysTwoPlaces() {
            assertThat(AttendanceService.percentage(1, 1).scale()).isEqualTo(2);
            assertThat(AttendanceService.percentage(0, 0).scale()).isEqualTo(2);
        }

        @Test
        @DisplayName("75% sits exactly on the default threshold and is NOT flagged")
        void thresholdBoundary() {
            // The sweep uses a strict `< threshold`, so a student at exactly 75%
            // passes. Off-by-one here would flag a whole cohort.
            BigDecimal exactly75 = AttendanceService.percentage(15, 20);

            assertThat(exactly75).isEqualByComparingTo(new BigDecimal("75.00"));
            assertThat(exactly75.doubleValue() < 75.0).isFalse();
        }
    }

    @Nested
    @DisplayName("Status parsing")
    class Parsing {

        @Test
        @DisplayName("stored values are lowercase")
        void lowercase() {
            assertThat(AttendanceStatus.PRESENT.getValue()).isEqualTo("present");
            assertThat(AttendanceStatus.LEAVE.getValue()).isEqualTo("leave");
        }

        @Test
        @DisplayName("'leave' parses — it was added by a later migration")
        void leaveIsSupported() {
            // Added by 2025_08_03_131626; a mapping that predated it would reject
            // rows written since.
            assertThat(AttendanceStatus.parse("leave")).contains(AttendanceStatus.LEAVE);
        }

        @Test
        @DisplayName("parses case-insensitively; unknown values are empty, not exceptions")
        void tolerantParsing() {
            assertThat(AttendanceStatus.parse("PRESENT")).contains(AttendanceStatus.PRESENT);
            assertThat(AttendanceStatus.parse("nonsense")).isEmpty();
            assertThat(AttendanceStatus.parse(null)).isEmpty();
        }
    }
}
