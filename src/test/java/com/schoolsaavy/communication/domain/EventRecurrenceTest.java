package com.schoolsaavy.communication.domain;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pins how a recurring event expands into occurrences.
 *
 * <p>Expansion writes real rows, so an off-by-one here is not a display bug — it
 * puts a school event on a date nobody asked for, or drops one they did.
 */
class EventRecurrenceTest {

    private static final int LIMIT = 366;

    private static Event recurring(RecurrenceType type, String start, String end) {
        Event event = new Event();
        event.setEventDate(LocalDate.parse(start));
        event.setRecurring(true);
        event.setRecurrenceType(type);
        event.setRecurrenceEndDate(end == null ? null : LocalDate.parse(end));
        return event;
    }

    @Nested
    @DisplayName("Cadence")
    class Cadence {

        @Test
        @DisplayName("daily steps one day at a time")
        void daily() {
            var dates = recurring(RecurrenceType.DAILY, "2026-03-01", "2026-03-05")
                    .recurrenceDates(LIMIT);

            assertThat(dates).containsExactly(
                    LocalDate.parse("2026-03-02"),
                    LocalDate.parse("2026-03-03"),
                    LocalDate.parse("2026-03-04"),
                    LocalDate.parse("2026-03-05"));
        }

        @Test
        @DisplayName("weekly steps seven days")
        void weekly() {
            var dates = recurring(RecurrenceType.WEEKLY, "2026-03-02", "2026-03-30")
                    .recurrenceDates(LIMIT);

            assertThat(dates).containsExactly(
                    LocalDate.parse("2026-03-09"),
                    LocalDate.parse("2026-03-16"),
                    LocalDate.parse("2026-03-23"),
                    LocalDate.parse("2026-03-30"));
        }

        @Test
        @DisplayName("monthly steps a calendar month")
        void monthly() {
            var dates = recurring(RecurrenceType.MONTHLY, "2026-01-15", "2026-04-15")
                    .recurrenceDates(LIMIT);

            assertThat(dates).containsExactly(
                    LocalDate.parse("2026-02-15"),
                    LocalDate.parse("2026-03-15"),
                    LocalDate.parse("2026-04-15"));
        }

        @Test
        @DisplayName("yearly steps a calendar year")
        void yearly() {
            var dates = recurring(RecurrenceType.YEARLY, "2026-06-01", "2029-06-01")
                    .recurrenceDates(LIMIT);

            assertThat(dates).hasSize(3);
            assertThat(dates.get(2)).isEqualTo(LocalDate.parse("2029-06-01"));
        }

        @Test
        @DisplayName("a monthly series from the 31st clamps to shorter months")
        void monthlyClamping() {
            var dates = recurring(RecurrenceType.MONTHLY, "2026-01-31", "2026-04-30")
                    .recurrenceDates(LIMIT);

            // plusMonths clamps rather than overflowing into the next month —
            // the same behaviour Carbon's addMonth() gives.
            assertThat(dates).first().isEqualTo(LocalDate.parse("2026-02-28"));
            assertThat(dates).doesNotContain(LocalDate.parse("2026-03-03"));
        }

        @Test
        @DisplayName("a leap day yearly series clamps to the 28th in common years")
        void leapDay() {
            var dates = recurring(RecurrenceType.YEARLY, "2028-02-29", "2030-03-01")
                    .recurrenceDates(LIMIT);

            assertThat(dates).containsExactly(
                    LocalDate.parse("2029-02-28"),
                    LocalDate.parse("2030-02-28"));
        }
    }

    @Nested
    @DisplayName("Boundaries")
    class Boundaries {

        @Test
        @DisplayName("the original date is not repeated as an occurrence")
        void excludesOriginal() {
            var dates = recurring(RecurrenceType.DAILY, "2026-03-01", "2026-03-03")
                    .recurrenceDates(LIMIT);

            assertThat(dates).doesNotContain(LocalDate.parse("2026-03-01"));
        }

        @Test
        @DisplayName("the end date is inclusive")
        void endDateInclusive() {
            var dates = recurring(RecurrenceType.DAILY, "2026-03-01", "2026-03-02")
                    .recurrenceDates(LIMIT);

            assertThat(dates).containsExactly(LocalDate.parse("2026-03-02"));
        }

        @Test
        @DisplayName("an end date equal to the start yields nothing")
        void sameDay() {
            assertThat(recurring(RecurrenceType.DAILY, "2026-03-01", "2026-03-01")
                    .recurrenceDates(LIMIT)).isEmpty();
        }

        @Test
        @DisplayName("an end date before the start yields nothing")
        void endBeforeStart() {
            assertThat(recurring(RecurrenceType.DAILY, "2026-03-10", "2026-03-01")
                    .recurrenceDates(LIMIT)).isEmpty();
        }
    }

    @Nested
    @DisplayName("Guards")
    class Guards {

        @Test
        @DisplayName("a non-recurring event yields nothing even with a type and end date")
        void notRecurring() {
            Event event = recurring(RecurrenceType.DAILY, "2026-03-01", "2026-03-10");
            event.setRecurring(false);

            assertThat(event.recurrenceDates(LIMIT)).isEmpty();
        }

        @Test
        @DisplayName("a missing recurrence type yields nothing")
        void noType() {
            Event event = recurring(null, "2026-03-01", "2026-03-10");

            assertThat(event.recurrenceDates(LIMIT)).isEmpty();
        }

        @Test
        @DisplayName("a missing end date yields nothing rather than looping forever")
        void noEndDate() {
            Event event = recurring(RecurrenceType.DAILY, "2026-03-01", null);

            assertThat(event.recurrenceDates(LIMIT)).isEmpty();
        }
    }

    @Nested
    @DisplayName("A30 — the cap")
    class Cap {

        @Test
        @DisplayName("expansion stops at the limit instead of running unbounded")
        void respectsLimit() {
            // Ten years of daily recurrence: ~3,650 rows in the source, in one
            // web request.
            var dates = recurring(RecurrenceType.DAILY, "2026-01-01", "2036-01-01")
                    .recurrenceDates(LIMIT);

            assertThat(dates).hasSizeLessThanOrEqualTo(LIMIT);
        }

        @Test
        @DisplayName("a year of daily recurrence still fits under the cap")
        void yearOfDailyFits() {
            var dates = recurring(RecurrenceType.DAILY, "2026-01-01", "2026-12-31")
                    .recurrenceDates(LIMIT);

            // 364 occurrences excluding the original — a legitimate series is
            // not rejected by the guard.
            assertThat(dates).hasSize(364);
        }

        @Test
        @DisplayName("a smaller limit truncates rather than throwing")
        void smallLimit() {
            List<LocalDate> dates = recurring(RecurrenceType.DAILY, "2026-01-01", "2026-12-31")
                    .recurrenceDates(5);

            assertThat(dates).hasSizeLessThanOrEqualTo(5);
        }
    }
}
