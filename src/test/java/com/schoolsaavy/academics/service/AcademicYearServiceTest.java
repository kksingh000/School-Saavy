package com.schoolsaavy.academics.service;

import com.schoolsaavy.academics.domain.AcademicYear;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pins the derived academic-year logic — label arithmetic, promotion-window
 * predicates and the display-name default.
 *
 * <p>These are pure functions over an entity, so they are testable without a
 * database, which is where the real risk in this module sits.
 */
class AcademicYearServiceTest {

    private static AcademicYear year(AcademicYear.Status status,
                                     LocalDate promotionStart,
                                     LocalDate promotionEnd) {
        AcademicYear y = new AcademicYear();
        y.setYearLabel("2024-25");
        y.setStatus(status);
        y.setPromotionStartDate(promotionStart);
        y.setPromotionEndDate(promotionEnd);
        return y;
    }

    @Nested
    @DisplayName("Next-year label arithmetic")
    class NextLabel {

        @ParameterizedTest(name = "\"{0}\" -> \"{1}\"")
        @CsvSource({
                "2024-25, 2025-26",
                "2025-26, 2026-27",
                "1999-00, 2000-01",
                "2009-10, 2010-11",
        })
        @DisplayName("increments both halves and keeps the two-digit suffix")
        void increments(String current, String expected) {
            assertThat(AcademicYearService.nextYearLabel(current)).isEqualTo(expected);
        }

        @ParameterizedTest(name = "\"{0}\" -> null")
        @ValueSource(strings = {"2024", "2024-25-26", "abc-de", ""})
        @DisplayName("returns null for a label that is not two numeric parts")
        void malformedIsNull(String malformed) {
            assertThat(AcademicYearService.nextYearLabel(malformed)).isNull();
        }

        @ParameterizedTest
        @NullSource
        @DisplayName("a null label is null, not an exception")
        void nullIsNull(String label) {
            assertThat(AcademicYearService.nextYearLabel(label)).isNull();
        }

        @Test
        @DisplayName("the hard-coded '20' century prefix breaks in 2100 — preserved as-is")
        void centuryPrefixIsHardCoded() {
            // The source builds the end year as (int)('20' . $suffix), so a
            // 22nd-century label wraps to 2100 rather than 2200. Documented rather
            // than fixed: changing it would alter generated labels.
            assertThat(AcademicYearService.nextYearLabel("2199-00")).isEqualTo("2200-01");
        }
    }

    @Nested
    @DisplayName("Display-name default")
    class DisplayName_ {

        @ParameterizedTest(name = "\"{0}\" -> \"{1}\"")
        @CsvSource({
                "2024-25, Academic Year 2024-2025",
                "2025-26, Academic Year 2025-2026",
        })
        @DisplayName("widens the two-digit suffix by inserting '20'")
        void widensSuffix(String label, String expected) {
            assertThat(AcademicYearService.defaultDisplayName(label)).isEqualTo(expected);
        }
    }

    @Nested
    @DisplayName("isPromotionPeriod")
    class PromotionPeriod {

        private static final LocalDate TODAY = LocalDate.of(2026, 4, 15);

        @Test
        @DisplayName("true when the status says so, regardless of dates")
        void statusWins() {
            var y = year(AcademicYear.Status.PROMOTION_PERIOD, null, null);

            assertThat(AcademicYearService.isPromotionPeriod(y, TODAY)).isTrue();
        }

        @Test
        @DisplayName("true when today falls inside the window, even if the status has not advanced")
        void windowAlsoCounts() {
            var y = year(AcademicYear.Status.ACTIVE,
                    LocalDate.of(2026, 4, 1), LocalDate.of(2026, 4, 30));

            // A year can read as "in promotion" without its status ever being moved.
            assertThat(AcademicYearService.isPromotionPeriod(y, TODAY)).isTrue();
        }

        @Test
        @DisplayName("window boundaries are inclusive, matching Carbon's between()")
        void boundariesInclusive() {
            var y = year(AcademicYear.Status.ACTIVE,
                    LocalDate.of(2026, 4, 15), LocalDate.of(2026, 4, 20));

            assertThat(AcademicYearService.isPromotionPeriod(y, LocalDate.of(2026, 4, 15))).isTrue();
            assertThat(AcademicYearService.isPromotionPeriod(y, LocalDate.of(2026, 4, 20))).isTrue();
            assertThat(AcademicYearService.isPromotionPeriod(y, LocalDate.of(2026, 4, 21))).isFalse();
        }

        @Test
        @DisplayName("false when outside the window and the status is not promotion_period")
        void outsideWindow() {
            var y = year(AcademicYear.Status.ACTIVE,
                    LocalDate.of(2026, 5, 1), LocalDate.of(2026, 5, 30));

            assertThat(AcademicYearService.isPromotionPeriod(y, TODAY)).isFalse();
        }

        @Test
        @DisplayName("a half-configured window never matches — both dates are required")
        void partialWindow() {
            var openEnded = year(AcademicYear.Status.ACTIVE, LocalDate.of(2026, 1, 1), null);

            assertThat(AcademicYearService.isPromotionPeriod(openEnded, TODAY)).isFalse();
        }
    }

    @Nested
    @DisplayName("canStartPromotion")
    class CanStart {

        private static final LocalDate TODAY = LocalDate.of(2026, 4, 15);

        @Test
        @DisplayName("allowed once the start date has arrived and the year is active")
        void allowed() {
            var y = year(AcademicYear.Status.ACTIVE, LocalDate.of(2026, 4, 1), null);

            assertThat(AcademicYearService.canStartPromotion(y, TODAY)).isTrue();
        }

        @Test
        @DisplayName("allowed on the start date itself")
        void allowedOnStartDate() {
            var y = year(AcademicYear.Status.ACTIVE, TODAY, null);

            assertThat(AcademicYearService.canStartPromotion(y, TODAY)).isTrue();
        }

        @Test
        @DisplayName("blocked before the start date")
        void blockedBeforeStart() {
            var y = year(AcademicYear.Status.ACTIVE, LocalDate.of(2026, 5, 1), null);

            assertThat(AcademicYearService.canStartPromotion(y, TODAY)).isFalse();
        }

        @Test
        @DisplayName("blocked when no start date is configured")
        void blockedWithoutStartDate() {
            var y = year(AcademicYear.Status.ACTIVE, null, null);

            assertThat(AcademicYearService.canStartPromotion(y, TODAY)).isFalse();
        }

        @Test
        @DisplayName("blocked for upcoming and completed years")
        void blockedByStatus() {
            var upcoming = year(AcademicYear.Status.UPCOMING, LocalDate.of(2026, 4, 1), null);
            var completed = year(AcademicYear.Status.COMPLETED, LocalDate.of(2026, 4, 1), null);

            assertThat(AcademicYearService.canStartPromotion(upcoming, TODAY)).isFalse();
            assertThat(AcademicYearService.canStartPromotion(completed, TODAY)).isFalse();
        }

        @Test
        @DisplayName("re-startable while already in promotion_period")
        void idempotentWhileInPeriod() {
            var y = year(AcademicYear.Status.PROMOTION_PERIOD, LocalDate.of(2026, 4, 1), null);

            assertThat(AcademicYearService.canStartPromotion(y, TODAY)).isTrue();
        }
    }

    @Nested
    @DisplayName("promotionDaysRemaining")
    class DaysRemaining {

        private static final LocalDate TODAY = LocalDate.of(2026, 4, 15);

        @Test
        @DisplayName("counts whole days to the end date")
        void countsDays() {
            var y = year(AcademicYear.Status.ACTIVE, null, LocalDate.of(2026, 4, 25));

            assertThat(AcademicYearService.promotionDaysRemaining(y, TODAY)).isEqualTo(10L);
        }

        @Test
        @DisplayName("clamps to 0 once the end date has passed, rather than going negative")
        void clampsAtZero() {
            var y = year(AcademicYear.Status.ACTIVE, null, LocalDate.of(2026, 4, 1));

            assertThat(AcademicYearService.promotionDaysRemaining(y, TODAY)).isZero();
        }

        @Test
        @DisplayName("0 on the end date itself")
        void zeroOnEndDate() {
            var y = year(AcademicYear.Status.ACTIVE, null, TODAY);

            assertThat(AcademicYearService.promotionDaysRemaining(y, TODAY)).isZero();
        }

        @Test
        @DisplayName("null when no end date is configured")
        void nullWithoutEndDate() {
            var y = year(AcademicYear.Status.ACTIVE, null, null);

            assertThat(AcademicYearService.promotionDaysRemaining(y, TODAY)).isNull();
        }
    }
}
