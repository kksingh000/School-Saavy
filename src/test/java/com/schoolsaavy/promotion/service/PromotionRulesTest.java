package com.schoolsaavy.promotion.service;

import com.schoolsaavy.promotion.service.PromotionRules.Evaluation;
import com.schoolsaavy.promotion.service.PromotionRules.Performance;
import com.schoolsaavy.promotion.service.PromotionRules.Thresholds;
import com.schoolsaavy.promotion.service.PromotionRules.Weightings;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pins the decision that holds a child back a year.
 *
 * <p>Assertions are exact — no tolerance. A student on the boundary must land the
 * same way every time, and the weighted score is shown to parents.
 */
class PromotionRulesTest {

    private static BigDecimal bd(String value) {
        return new BigDecimal(value);
    }

    /** The source's defaults: 75% attendance, 40/40 averages, 50% overall. */
    private static Thresholds standard() {
        return new Thresholds(bd("75"), bd("40"), bd("40"), bd("50"), BigDecimal.ZERO);
    }

    private static Performance performance(String attendance, String assignment, String assessment) {
        return new Performance(bd(attendance), bd(assignment), bd(assessment));
    }

    private static Evaluation evaluate(Performance performance, Thresholds thresholds) {
        return PromotionRules.evaluate(performance, thresholds, Weightings.defaults());
    }

    @Nested
    @DisplayName("The weighted score")
    class WeightedScore {

        @Test
        @DisplayName("is the 20/40/40 weighted sum of the three components")
        void defaultWeighting() {
            // 90*0.2 + 80*0.4 + 70*0.4 = 18 + 32 + 28 = 78
            var result = evaluate(performance("90", "80", "70"), standard());

            assertThat(result.weightedScore()).isEqualByComparingTo("78.00");
        }

        @Test
        @DisplayName("honours custom weightings")
        void customWeighting() {
            // 100*0.5 + 60*0.3 + 40*0.2 = 50 + 18 + 8 = 76
            var result = PromotionRules.evaluate(
                    performance("100", "60", "40"), standard(),
                    new Weightings(bd("50"), bd("30"), bd("20")));

            assertThat(result.weightedScore()).isEqualByComparingTo("76.00");
        }

        @Test
        @DisplayName("is rounded to two places")
        void twoPlaces() {
            var result = evaluate(performance("83.333", "77.777", "61.111"), standard());

            assertThat(result.weightedScore().scale()).isEqualTo(2);
        }

        @Test
        @DisplayName("a student with nothing recorded scores zero, not an error")
        void noPerformance() {
            var result = PromotionRules.evaluate(
                    new Performance(null, null, null), standard(), Weightings.defaults());

            assertThat(result.weightedScore()).isEqualByComparingTo("0.00");
            assertThat(result.eligibleForPromotion()).isFalse();
        }
    }

    @Nested
    @DisplayName("Individual thresholds")
    class Individual {

        @Test
        @DisplayName("a student clearing everything is promoted")
        void allMet() {
            var result = evaluate(performance("90", "80", "70"), standard());

            assertThat(result.eligibleForPromotion()).isTrue();
            assertThat(result.failedCriteria()).isEmpty();
            assertThat(result.reason()).isEqualTo("Meets all promotion criteria");
        }

        @Test
        @DisplayName("exactly meeting a threshold passes — the comparison is inclusive")
        void boundaryInclusive() {
            // Attendance exactly 75, assignment exactly 40, assessment exactly 40.
            // Weighted: 75*0.2 + 40*0.4 + 40*0.4 = 15 + 16 + 16 = 47 — below 50.
            var result = evaluate(performance("75", "40", "40"), standard());

            assertThat(result.attendanceMet()).isTrue();
            assertThat(result.assignmentMet()).isTrue();
            assertThat(result.assessmentMet()).isTrue();
            assertThat(result.overallMet())
                    .as("47 < 50, so this student fails on the overall despite clearing each part")
                    .isFalse();
            assertThat(result.eligibleForPromotion()).isFalse();
        }

        @Test
        @DisplayName("a fraction below a threshold fails")
        void justBelow() {
            var result = evaluate(performance("74.99", "80", "80"), standard());

            assertThat(result.attendanceMet()).isFalse();
            assertThat(result.eligibleForPromotion()).isFalse();
        }

        @Test
        @DisplayName("a null threshold is no requirement, not a zero one")
        void nullThreshold() {
            var noAttendanceRule = new Thresholds(null, bd("40"), bd("40"), bd("50"), BigDecimal.ZERO);

            // 10% attendance, but no attendance requirement configured.
            var result = evaluate(performance("10", "90", "90"), noAttendanceRule);

            assertThat(result.attendanceMet()).isTrue();
            assertThat(result.eligibleForPromotion()).isTrue();
        }
    }

    @Nested
    @DisplayName("Failure reasons")
    class Reasons {

        @Test
        @DisplayName("names the attendance shortfall")
        void attendanceReason() {
            var result = evaluate(performance("50", "80", "80"), standard());

            assertThat(result.failedCriteria()).containsExactly("insufficient attendance");
            assertThat(result.reason()).isEqualTo("Failed due to: insufficient attendance");
        }

        @Test
        @DisplayName("lists several shortfalls in the source's order")
        void multipleReasons() {
            var result = evaluate(performance("50", "20", "10"), standard());

            assertThat(result.failedCriteria()).containsExactly(
                    "insufficient attendance",
                    "low assignment performance",
                    "poor assessment results");
        }

        @Test
        @DisplayName("a student failing only the overall gets an empty reason list")
        void overallOnlyFailure() {
            // Each component clears its own bar, the weighted total does not.
            var result = evaluate(performance("75", "40", "40"), standard());

            assertThat(result.eligibleForPromotion()).isFalse();
            assertThat(result.failedCriteria())
                    .as("the source's reason builder does not mention the overall score")
                    .isEmpty();
            assertThat(result.reason())
                    .as("which produces this trailing-colon message — preserved")
                    .isEqualTo("Failed due to: ");
        }
    }

    @Nested
    @DisplayName("Grace marks")
    class Grace {

        private static Thresholds withGrace(String marks) {
            return new Thresholds(bd("75"), bd("40"), bd("40"), bd("50"), bd(marks));
        }

        @Test
        @DisplayName("grace can rescue a student just short on the overall score")
        void graceRescues() {
            // Weighted 47, needs 50, 5 marks of grace -> 52.
            var result = evaluate(performance("75", "40", "40"), withGrace("5"));

            assertThat(result.overallMet()).isFalse();
            assertThat(result.graceApplicable()).isTrue();
            assertThat(result.scoreWithGrace()).isEqualByComparingTo("52.00");
            assertThat(result.eligibleForPromotion()).isTrue();
        }

        @Test
        @DisplayName("grace that is not enough does not rescue")
        void graceInsufficient() {
            // Weighted 47, needs 50, only 2 marks -> 49.
            var result = evaluate(performance("75", "40", "40"), withGrace("2"));

            assertThat(result.graceApplicable()).isFalse();
            assertThat(result.eligibleForPromotion()).isFalse();
        }

        @Test
        @DisplayName("grace does NOT rescue a student short on attendance")
        void graceDoesNotCoverAttendance() {
            // Overall would be fine with grace, but attendance is below 75.
            var result = evaluate(performance("60", "90", "90"), withGrace("50"));

            assertThat(result.attendanceMet()).isFalse();
            assertThat(result.eligibleForPromotion())
                    .as("grace applies to the overall score only — the source's rule")
                    .isFalse();
        }

        @Test
        @DisplayName("grace is not considered when the overall score already passes")
        void graceNotConsideredWhenPassing() {
            var result = evaluate(performance("90", "80", "70"), withGrace("10"));

            assertThat(result.overallMet()).isTrue();
            assertThat(result.graceApplicable()).isFalse();
            assertThat(result.scoreWithGrace())
                    .as("not computed when it cannot matter")
                    .isNull();
        }

        @Test
        @DisplayName("zero grace is the same as none")
        void zeroGrace() {
            var result = evaluate(performance("75", "40", "40"), withGrace("0"));

            assertThat(result.graceApplicable()).isFalse();
            assertThat(result.scoreWithGrace()).isNull();
        }

        @Test
        @DisplayName("a null grace value is handled as zero")
        void nullGrace() {
            var noGrace = new Thresholds(bd("75"), bd("40"), bd("40"), bd("50"), null);

            assertThat(evaluate(performance("75", "40", "40"), noGrace).graceApplicable()).isFalse();
        }
    }

    @Nested
    @DisplayName("A44 — weightings are never validated at the point of use")
    class WeightingValidation {

        @Test
        @DisplayName("the default weightings sum to 100")
        void defaultsAreValid() {
            assertThat(Weightings.defaults().sumsTo100()).isTrue();
        }

        @Test
        @DisplayName("weightings summing to 150 are accepted and inflate every score")
        void oversumIsAccepted() {
            var broken = new Weightings(bd("50"), bd("50"), bd("50"));

            assertThat(broken.sumsTo100()).isFalse();

            // 80*0.5 * 3 = 120, compared against a percentage threshold.
            var result = PromotionRules.evaluate(
                    performance("80", "80", "80"), standard(), broken);

            assertThat(result.weightedScore())
                    .as("evaluateStudent() never calls validateWeightages(); nothing refuses this")
                    .isEqualByComparingTo("120.00");
            assertThat(result.eligibleForPromotion()).isTrue();
        }

        @Test
        @DisplayName("weightings summing to 50 are accepted and suppress every score")
        void undersumIsAccepted() {
            var broken = new Weightings(bd("10"), bd("20"), bd("20"));

            assertThat(broken.sumsTo100()).isFalse();

            // A student at 100% across the board scores 50 — barely passing.
            var result = PromotionRules.evaluate(
                    performance("100", "100", "100"), standard(), broken);

            assertThat(result.weightedScore()).isEqualByComparingTo("50.00");
        }
    }
}
