package com.schoolsaavy.assignment.service;

import com.schoolsaavy.assignment.domain.Assignment;
import com.schoolsaavy.assignment.domain.AssignmentType;
import com.schoolsaavy.assignment.domain.SubmissionStatus;
import com.schoolsaavy.common.exception.ApiExceptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Pins the grading rules, including the dead branch that D-031 revives.
 */
class GradingRulesTest {

    private static Assignment assignment(AssignmentType type, int maxMarks) {
        Assignment a = new Assignment();
        a.setType(type);
        a.setMaxMarks(maxMarks);
        return a;
    }

    @Nested
    @DisplayName("Types that require a numeric mark")
    class RequiresMarks {

        @ParameterizedTest(name = "{0} requires marks")
        @EnumSource(value = AssignmentType.class, names = {"QUIZ", "ASSESSMENT", "PROJECT"})
        void requires(AssignmentType type) {
            assertThat(type.requiresNumericalMarks()).isTrue();
            assertThat(type.allowsFeedbackOnlyGrading()).isFalse();
        }

        @ParameterizedTest(name = "{0} rejects a feedback-only grade")
        @EnumSource(value = AssignmentType.class, names = {"QUIZ", "ASSESSMENT", "PROJECT"})
        void rejectsFeedbackOnly(AssignmentType type) {
            assertThatThrownBy(() ->
                    GradingRules.validate(assignment(type, 100), null, "Good effort"))
                    .isInstanceOf(ApiExceptions.BusinessRule.class)
                    .hasMessageContaining("requires numerical marks for grading");
        }
    }

    @Nested
    @DisplayName("Feedback-only grading — the branch D-031 revives")
    class FeedbackOnly {

        @ParameterizedTest(name = "{0} allows feedback-only")
        @EnumSource(value = AssignmentType.class, names = {"HOMEWORK", "CLASSWORK"})
        @DisplayName("homework and classwork accept feedback with no mark")
        void allowsFeedbackOnly(AssignmentType type) {
            // In the source this path is UNREACHABLE: requiresNumericalMarks() ORs
            // in `!is_null($max_marks)`, and max_marks is INT NOT NULL DEFAULT 100.
            // So grading homework by feedback alone is rejected today (A25).
            assertThat(type.requiresNumericalMarks()).isFalse();
            assertThat(type.allowsFeedbackOnlyGrading()).isTrue();

            assertThatCode(() ->
                    GradingRules.validate(assignment(type, 100), null, "Well reasoned."))
                    .doesNotThrowAnyException();
        }

        @Test
        @DisplayName("but an empty grade is still rejected — something must be supplied")
        void rejectsEmptyGrade() {
            assertThatThrownBy(() ->
                    GradingRules.validate(assignment(AssignmentType.HOMEWORK, 100), null, null))
                    .isInstanceOf(ApiExceptions.BusinessRule.class)
                    .hasMessage("Either marks or teacher feedback must be provided for grading.");
        }

        @Test
        @DisplayName("blank feedback counts as no feedback")
        void blankFeedbackIsNoFeedback() {
            assertThatThrownBy(() ->
                    GradingRules.validate(assignment(AssignmentType.CLASSWORK, 100), null, "   "))
                    .isInstanceOf(ApiExceptions.BusinessRule.class)
                    .hasMessageContaining("must be provided for grading");
        }

        @Test
        @DisplayName("homework still accepts a mark when one is given")
        void marksStillAccepted() {
            assertThatCode(() -> GradingRules.validate(
                    assignment(AssignmentType.HOMEWORK, 50), new BigDecimal("42"), null))
                    .doesNotThrowAnyException();
        }
    }

    @Nested
    @DisplayName("Bounds")
    class Bounds {

        @Test
        @DisplayName("a mark above max_marks is rejected, naming both figures")
        void rejectsAboveMax() {
            assertThatThrownBy(() -> GradingRules.validate(
                    assignment(AssignmentType.QUIZ, 50), new BigDecimal("51"), null))
                    .isInstanceOf(ApiExceptions.BusinessRule.class)
                    .hasMessage("Marks obtained (51) cannot exceed maximum marks (50).");
        }

        @Test
        @DisplayName("a mark exactly at max_marks is accepted")
        void acceptsExactlyMax() {
            assertThatCode(() -> GradingRules.validate(
                    assignment(AssignmentType.QUIZ, 50), new BigDecimal("50"), null))
                    .doesNotThrowAnyException();
        }

        @Test
        @DisplayName("a negative mark is rejected")
        void rejectsNegative() {
            assertThatThrownBy(() -> GradingRules.validate(
                    assignment(AssignmentType.QUIZ, 50), new BigDecimal("-1"), null))
                    .isInstanceOf(ApiExceptions.BusinessRule.class)
                    .hasMessage("Marks obtained cannot be negative.");
        }

        @Test
        @DisplayName("zero is a valid mark")
        void acceptsZero() {
            assertThatCode(() -> GradingRules.validate(
                    assignment(AssignmentType.QUIZ, 50), BigDecimal.ZERO, null))
                    .doesNotThrowAnyException();
        }

        @Test
        @DisplayName("max_marks = 0 is treated as a real ceiling, unlike the source")
        void zeroMaxIsEnforced() {
            // PHP guards the bound with `if ($assignment->max_marks && ...)`, and 0
            // is falsy — so the source would accept ANY mark on such an assignment.
            // Deliberately not reproduced.
            assertThatThrownBy(() -> GradingRules.validate(
                    assignment(AssignmentType.QUIZ, 0), new BigDecimal("5"), null))
                    .isInstanceOf(ApiExceptions.BusinessRule.class)
                    .hasMessageContaining("cannot exceed maximum marks (0)");
        }

        @Test
        @DisplayName("the message renders marks without trailing zeros, as PHP would")
        void messageFormatting() {
            assertThatThrownBy(() -> GradingRules.validate(
                    assignment(AssignmentType.QUIZ, 10), new BigDecimal("10.50"), null))
                    .hasMessageContaining("Marks obtained (10.5)");
        }
    }

    @Nested
    @DisplayName("Which submissions can be graded")
    class Gradable {

        @ParameterizedTest(name = "{0} is gradable")
        @EnumSource(value = SubmissionStatus.class, names = {"SUBMITTED", "RETURNED"})
        void gradable(SubmissionStatus status) {
            assertThat(status.isGradable()).isTrue();
        }

        @ParameterizedTest(name = "{0} is NOT gradable")
        @EnumSource(value = SubmissionStatus.class, names = {"PENDING", "GRADED"})
        @DisplayName("pending cannot be graded, and neither can an already-graded submission")
        void notGradable(SubmissionStatus status) {
            // Re-grading requires returning the work for revision first — worth
            // pinning, since it is not obvious that GRADED is excluded.
            assertThat(status.isGradable()).isFalse();
        }
    }
}
