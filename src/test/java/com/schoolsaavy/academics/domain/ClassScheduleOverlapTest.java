package com.schoolsaavy.academics.domain;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.LocalTime;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pins the timetable overlap rule.
 *
 * <p>The source spells the conflict test out as three OR'd SQL predicates:
 * <ol>
 *   <li>{@code start <= new.start AND end > new.start} — new start inside existing</li>
 *   <li>{@code start < new.end AND end >= new.end} — new end inside existing</li>
 *   <li>{@code start >= new.start AND end <= new.end} — existing inside new</li>
 * </ol>
 * Their union is exactly the half-open interval test
 * {@code existing.start < new.end AND existing.end > new.start}, which is what the
 * repository query uses. These tests assert the two formulations agree, including
 * at the boundaries — where a half-open reading is what makes back-to-back periods
 * legal.
 */
class ClassScheduleOverlapTest {

    private static ClassSchedule period(String start, String end) {
        ClassSchedule s = new ClassSchedule();
        s.setStartTime(LocalTime.parse(start));
        s.setEndTime(LocalTime.parse(end));
        return s;
    }

    /** The source's three-predicate union, for cross-checking. */
    private static boolean sourceOverlap(LocalTime exStart, LocalTime exEnd,
                                         LocalTime newStart, LocalTime newEnd) {
        boolean startInside = !exStart.isAfter(newStart) && exEnd.isAfter(newStart);
        boolean endInside = exStart.isBefore(newEnd) && !exEnd.isBefore(newEnd);
        boolean encompassed = !exStart.isBefore(newStart) && !exEnd.isAfter(newEnd);
        return startInside || endInside || encompassed;
    }

    @Nested
    @DisplayName("Overlap detection")
    class Overlap {

        @ParameterizedTest(name = "existing {0}-{1} vs new {2}-{3} -> conflict={4}")
        @CsvSource({
                // identical
                "09:00, 09:45, 09:00, 09:45, true",
                // new starts inside existing
                "09:00, 09:45, 09:30, 10:15, true",
                // new ends inside existing
                "09:00, 09:45, 08:30, 09:15, true",
                // new fully contains existing
                "09:15, 09:30, 09:00, 10:00, true",
                // existing fully contains new
                "09:00, 10:00, 09:15, 09:30, true",
                // adjacent: existing ends exactly as new begins
                "09:00, 09:45, 09:45, 10:30, false",
                // adjacent the other way
                "09:45, 10:30, 09:00, 09:45, false",
                // clearly apart
                "09:00, 09:45, 11:00, 11:45, false",
        })
        void detectsOverlap(String exStart, String exEnd,
                            String newStart, String newEnd, boolean expected) {
            var existing = period(exStart, exEnd);

            assertThat(existing.overlaps(LocalTime.parse(newStart), LocalTime.parse(newEnd)))
                    .isEqualTo(expected);
        }

        @Test
        @DisplayName("back-to-back periods do not clash — the boundary case that matters")
        void backToBackIsLegal() {
            // A school day is a chain of adjacent periods; treating the shared
            // boundary as a conflict would make every timetable unsaveable.
            var first = period("09:00", "09:45");

            assertThat(first.overlaps(LocalTime.parse("09:45"), LocalTime.parse("10:30")))
                    .isFalse();
        }
    }

    @Nested
    @DisplayName("Equivalence with the source's three predicates")
    class Equivalence {

        @Test
        @DisplayName("the simplified test agrees with the source across a full grid")
        void agreesEverywhere() {
            // Exhaustive over 15-minute slots from 08:00 to 12:00, both intervals.
            LocalTime dayStart = LocalTime.of(8, 0);
            int slots = 16;                     // 4 hours in 15-minute steps

            int compared = 0;
            for (int a = 0; a < slots; a++) {
                for (int b = a + 1; b <= slots; b++) {
                    LocalTime exStart = dayStart.plusMinutes(a * 15L);
                    LocalTime exEnd = dayStart.plusMinutes(b * 15L);
                    var existing = period(exStart.toString(), exEnd.toString());

                    for (int c = 0; c < slots; c++) {
                        for (int d = c + 1; d <= slots; d++) {
                            LocalTime newStart = dayStart.plusMinutes(c * 15L);
                            LocalTime newEnd = dayStart.plusMinutes(d * 15L);

                            assertThat(existing.overlaps(newStart, newEnd))
                                    .as("existing %s-%s vs new %s-%s",
                                            exStart, exEnd, newStart, newEnd)
                                    .isEqualTo(sourceOverlap(exStart, exEnd, newStart, newEnd));
                            compared++;
                        }
                    }
                }
            }

            assertThat(compared)
                    .as("the grid should actually have been exercised")
                    .isGreaterThan(10_000);
        }
    }

    @Nested
    @DisplayName("Weekday enum")
    class WeekdayMapping {

        @Test
        @DisplayName("stored values are lowercase")
        void lowercaseValues() {
            assertThat(Weekday.MONDAY.getValue()).isEqualTo("monday");
            assertThat(Weekday.SUNDAY.getValue()).isEqualTo("sunday");
        }

        @Test
        @DisplayName("parses case-insensitively, as the enum column is matched")
        void parsesCaseInsensitively() {
            assertThat(Weekday.parse("MONDAY")).contains(Weekday.MONDAY);
            assertThat(Weekday.parse("Monday")).contains(Weekday.MONDAY);
            assertThat(Weekday.parse("nonsense")).isEmpty();
            assertThat(Weekday.parse(null)).isEmpty();
        }

        @Test
        @DisplayName("round-trips through java.time.DayOfWeek")
        void roundTrips() {
            for (Weekday day : Weekday.values()) {
                assertThat(Weekday.from(day.toJavaDayOfWeek())).isEqualTo(day);
            }
            assertThat(Weekday.MONDAY.toJavaDayOfWeek()).isEqualTo(java.time.DayOfWeek.MONDAY);
            assertThat(Weekday.SUNDAY.toJavaDayOfWeek()).isEqualTo(java.time.DayOfWeek.SUNDAY);
        }
    }
}
