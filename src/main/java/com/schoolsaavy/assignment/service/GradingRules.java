package com.schoolsaavy.assignment.service;

import com.schoolsaavy.assignment.domain.Assignment;
import com.schoolsaavy.assignment.domain.AssignmentType;
import com.schoolsaavy.common.exception.ApiExceptions;

import java.math.BigDecimal;

/**
 * Validation applied when grading a submission — extracted from
 * {@code AssignmentService::gradeSubmission()}, where it sits inline.
 *
 * <p>Pulled out because it is pure, has four distinct failure modes with
 * user-visible messages, and is the part of the assignment flow most worth
 * pinning with tests.
 */
public final class GradingRules {

    private GradingRules() {
    }

    /**
     * Checks a proposed grade against the assignment's rules.
     *
     * <p>Failure messages are reproduced verbatim from the source, because they
     * surface directly to the teacher marking the work.
     *
     * @param marks    proposed mark; null means feedback-only
     * @param feedback proposed feedback; may be null
     * @throws ApiExceptions.BusinessRule when the combination is not permitted
     */
    public static void validate(Assignment assignment, BigDecimal marks, String feedback) {
        AssignmentType type = assignment.getType();

        if (type.requiresNumericalMarks()) {
            if (marks == null) {
                throw new ApiExceptions.BusinessRule(
                        "This " + type.getValue() + " assignment requires numerical marks for grading.");
            }
        } else if (marks == null && (feedback == null || feedback.isBlank())) {
            // Feedback-only grading is permitted for homework and classwork, but
            // something must be supplied — an empty grade is not a grade.
            throw new ApiExceptions.BusinessRule(
                    "Either marks or teacher feedback must be provided for grading.");
        }

        if (marks != null) {
            requireInRange(assignment, marks);
        }
    }

    /**
     * Bounds check, applied whenever a mark is present regardless of type.
     *
     * <p>{@code max_marks} is {@code NOT NULL DEFAULT 100}, so the source's
     * {@code if ($assignment->max_marks && ...)} guard is effectively always
     * taken — except for the one value PHP treats as falsy, {@code 0}. An
     * assignment configured with {@code max_marks = 0} therefore skips the upper
     * bound entirely in the source and accepts any mark. That quirk is
     * <em>not</em> reproduced: zero is treated as a real ceiling here, so a mark
     * above it is rejected rather than silently accepted.
     */
    private static void requireInRange(Assignment assignment, BigDecimal marks) {
        if (marks.signum() < 0) {
            throw new ApiExceptions.BusinessRule("Marks obtained cannot be negative.");
        }

        BigDecimal max = BigDecimal.valueOf(assignment.getMaxMarks());
        if (marks.compareTo(max) > 0) {
            throw new ApiExceptions.BusinessRule(
                    "Marks obtained (" + plain(marks) + ") cannot exceed maximum marks ("
                            + assignment.getMaxMarks() + ").");
        }
    }

    /**
     * Renders a mark the way PHP would interpolate it — no trailing zeros, no
     * scientific notation, so {@code 10.50} reads as {@code 10.5}.
     */
    private static String plain(BigDecimal value) {
        return value.stripTrailingZeros().toPlainString();
    }
}
