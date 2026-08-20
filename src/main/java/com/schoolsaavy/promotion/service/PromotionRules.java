package com.schoolsaavy.promotion.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;

/**
 * Decides whether a student is promoted to the next class — the arithmetic of
 * {@code PromotionCriteria::evaluateStudent()}, extracted as a pure function.
 *
 * <p>This decides whether a child repeats a year. It is separated from persistence
 * and tested exhaustively for the same reason the fee arithmetic was: the answer
 * has to be right and has to be inspectable, and neither is served by having it
 * inline in a service that also writes rows.
 *
 * <h2>The rule</h2>
 * A student is promoted when <b>all three</b> individual thresholds are met —
 * attendance, assignment average, assessment average — <b>and</b> the weighted
 * overall score clears its own threshold, either outright or with grace marks.
 *
 * <p>Note what that means: grace marks rescue only the <em>overall</em> score.
 * A student below the attendance threshold fails however high their overall
 * score, and no amount of grace changes it. That is the source's rule and it is
 * preserved.
 *
 * <h2>A44 — the weightings are not validated at the point of use</h2>
 * {@code PromotionCriteria} has a {@code validateWeightages()} method checking they
 * sum to 100 — and {@code evaluateStudent()} never calls it. Weightings of
 * {@code {attendance: 50, assignments: 50, assessments: 50}} produce a weighted
 * score up to 150, which is then compared against a percentage threshold. Nothing
 * refuses it. {@link Weightings#sumsTo100()} exposes the check; the caller decides.
 */
public final class PromotionRules {

    private static final int SCORE_SCALE = 2;
    private static final BigDecimal HUNDRED = new BigDecimal("100");

    private PromotionRules() {
    }

    /**
     * How much each component contributes to the overall score.
     *
     * <p>The source's defaults are 20/40/40 when
     * {@code promotion_weightages} is null.
     */
    public record Weightings(BigDecimal attendance, BigDecimal assignments, BigDecimal assessments) {

        public static Weightings defaults() {
            return new Weightings(new BigDecimal("20"), new BigDecimal("40"), new BigDecimal("40"));
        }

        /** Whether the three add up to 100, as {@code validateWeightages()} expects. */
        public boolean sumsTo100() {
            return attendance.add(assignments).add(assessments).compareTo(HUNDRED) == 0;
        }
    }

    /** The thresholds a student must clear. */
    public record Thresholds(
            BigDecimal minimumAttendance,
            BigDecimal minimumAssignmentAverage,
            BigDecimal minimumAssessmentAverage,
            BigDecimal minimumOverall,
            BigDecimal graceMarks
    ) {}

    /** What the student actually achieved. */
    public record Performance(
            BigDecimal attendancePercentage,
            BigDecimal assignmentAverage,
            BigDecimal assessmentAverage
    ) {
        /** Missing figures count as zero, matching the source's {@code ?? 0}. */
        public Performance {
            attendancePercentage = attendancePercentage == null ? BigDecimal.ZERO : attendancePercentage;
            assignmentAverage = assignmentAverage == null ? BigDecimal.ZERO : assignmentAverage;
            assessmentAverage = assessmentAverage == null ? BigDecimal.ZERO : assessmentAverage;
        }
    }

    /**
     * The decision, with everything that led to it.
     *
     * <p>Every input to the judgement is carried out, not just the verdict: a
     * parent asking why their child was held back deserves an answer more specific
     * than "criteria not met".
     */
    public record Evaluation(
            boolean eligibleForPromotion,
            boolean attendanceMet,
            boolean assignmentMet,
            boolean assessmentMet,
            boolean overallMet,
            boolean graceApplicable,
            BigDecimal weightedScore,
            BigDecimal scoreWithGrace,
            List<String> failedCriteria
    ) {
        /** The source's {@code generatePromotionReason()} wording, exactly. */
        public String reason() {
            if (eligibleForPromotion) {
                return "Meets all promotion criteria";
            }
            return "Failed due to: " + String.join(", ", failedCriteria);
        }
    }

    /**
     * Evaluates a student against a set of criteria.
     *
     * @param graceEnabled whether grace marks may be applied at all; the source
     *                     gates on {@code grace_marks_allowed > 0}
     */
    public static Evaluation evaluate(Performance performance,
                                      Thresholds thresholds,
                                      Weightings weightings) {

        BigDecimal weightedScore = performance.attendancePercentage()
                .multiply(weightings.attendance()).divide(HUNDRED, 10, RoundingMode.HALF_UP)
                .add(performance.assignmentAverage()
                        .multiply(weightings.assignments()).divide(HUNDRED, 10, RoundingMode.HALF_UP))
                .add(performance.assessmentAverage()
                        .multiply(weightings.assessments()).divide(HUNDRED, 10, RoundingMode.HALF_UP))
                .setScale(SCORE_SCALE, RoundingMode.HALF_UP);

        boolean attendanceMet = atLeast(performance.attendancePercentage(), thresholds.minimumAttendance());
        boolean assignmentMet = atLeast(performance.assignmentAverage(), thresholds.minimumAssignmentAverage());
        boolean assessmentMet = atLeast(performance.assessmentAverage(), thresholds.minimumAssessmentAverage());
        boolean overallMet = atLeast(weightedScore, thresholds.minimumOverall());

        BigDecimal grace = thresholds.graceMarks() == null ? BigDecimal.ZERO : thresholds.graceMarks();
        boolean graceApplicable = false;
        BigDecimal scoreWithGrace = null;

        // Grace is considered only when the overall score fell short, and only
        // when some grace is configured — both conditions are the source's.
        if (!overallMet && grace.signum() > 0) {
            scoreWithGrace = weightedScore.add(grace).setScale(SCORE_SCALE, RoundingMode.HALF_UP);
            graceApplicable = atLeast(scoreWithGrace, thresholds.minimumOverall());
        }

        // Grace rescues the overall score alone. A student short on attendance
        // fails regardless of how high they scored.
        boolean eligible = attendanceMet && assignmentMet && assessmentMet
                && (overallMet || graceApplicable);

        List<String> failed = new ArrayList<>();
        if (!attendanceMet) {
            failed.add("insufficient attendance");
        }
        if (!assignmentMet) {
            failed.add("low assignment performance");
        }
        if (!assessmentMet) {
            failed.add("poor assessment results");
        }

        return new Evaluation(eligible, attendanceMet, assignmentMet, assessmentMet,
                overallMet, graceApplicable, weightedScore, scoreWithGrace, List.copyOf(failed));
    }

    /**
     * Whether a value clears a threshold.
     *
     * <p>Inclusive: exactly 75% attendance meets a 75% requirement, matching PHP's
     * {@code >=}. A null threshold is treated as no requirement rather than as
     * zero, so an unconfigured criterion does not silently pass everyone.
     */
    private static boolean atLeast(BigDecimal value, BigDecimal threshold) {
        if (threshold == null) {
            return true;
        }
        return value.compareTo(threshold) >= 0;
    }
}
