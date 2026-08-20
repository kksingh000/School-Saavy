package com.schoolsaavy.assessment;

import com.schoolsaavy.assessment.domain.Assessment;
import com.schoolsaavy.assessment.domain.AssessmentResult;
import com.schoolsaavy.assessment.domain.AssessmentStatus;
import com.schoolsaavy.assessment.domain.ResultStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pins the assessment status machine and result arithmetic.
 *
 * <p>The status rule runs unattended every five minutes, so a mistake here would
 * silently rewrite exam states across every school.
 */
class AssessmentLifecycleTest {

    private static final LocalDate EXAM_DAY = LocalDate.of(2026, 8, 18);

    private static Assessment assessment(AssessmentStatus status, int totalMarks, int passingMarks) {
        Assessment a = new Assessment();
        a.setStatus(status);
        a.setAssessmentDate(EXAM_DAY);
        a.setStartTime(LocalTime.of(9, 0));
        a.setEndTime(LocalTime.of(11, 0));
        a.setTotalMarks(totalMarks);
        a.setPassingMarks(passingMarks);
        return a;
    }

    private static LocalDateTime at(int hour, int minute) {
        return EXAM_DAY.atTime(hour, minute);
    }

    @Nested
    @DisplayName("Clock-driven status")
    class ClockDriven {

        @Test
        @DisplayName("before the start time it stays scheduled")
        void beforeStart() {
            var a = assessment(AssessmentStatus.SCHEDULED, 100, 40);

            assertThat(a.statusAt(at(8, 59))).isEqualTo(AssessmentStatus.SCHEDULED);
        }

        @Test
        @DisplayName("at the start time it becomes in_progress")
        void atStart() {
            var a = assessment(AssessmentStatus.SCHEDULED, 100, 40);

            assertThat(a.statusAt(at(9, 0))).isEqualTo(AssessmentStatus.IN_PROGRESS);
        }

        @Test
        @DisplayName("during the window it is in_progress")
        void during() {
            var a = assessment(AssessmentStatus.SCHEDULED, 100, 40);

            assertThat(a.statusAt(at(10, 0))).isEqualTo(AssessmentStatus.IN_PROGRESS);
        }

        @Test
        @DisplayName("at the end time it becomes completed")
        void atEnd() {
            var a = assessment(AssessmentStatus.IN_PROGRESS, 100, 40);

            assertThat(a.statusAt(at(11, 0))).isEqualTo(AssessmentStatus.COMPLETED);
        }

        @Test
        @DisplayName("after the window it is completed")
        void after() {
            var a = assessment(AssessmentStatus.IN_PROGRESS, 100, 40);

            assertThat(a.statusAt(at(12, 0))).isEqualTo(AssessmentStatus.COMPLETED);
        }
    }

    @Nested
    @DisplayName("Statuses the clock must never touch")
    class Protected_ {

        @ParameterizedTest(name = "{0} is left alone")
        @EnumSource(value = AssessmentStatus.class, names = {"CANCELLED", "RESULTS_PUBLISHED", "COMPLETED"})
        @DisplayName("cancelled, results_published and completed are never rewritten")
        void notAdvanced(AssessmentStatus status) {
            var a = assessment(status, 100, 40);

            // A cancelled exam must not be resurrected by the clock, and one whose
            // results are out must not be walked back to completed.
            assertThat(a.statusAt(at(10, 0))).isEqualTo(status);
            assertThat(status.isAutoAdvanceable()).isFalse();
        }

        @ParameterizedTest(name = "{0} may be advanced")
        @EnumSource(value = AssessmentStatus.class, names = {"SCHEDULED", "IN_PROGRESS"})
        void advanceable(AssessmentStatus status) {
            assertThat(status.isAutoAdvanceable()).isTrue();
        }
    }

    @Nested
    @DisplayName("Pass threshold")
    class Passing {

        @ParameterizedTest(name = "{0}/100 with pass mark 40 -> pass={1}")
        @CsvSource({
                "40, true",     // exactly the threshold passes
                "41, true",
                "39, false",
                "0,  false",
                "100, true",
        })
        void threshold(String marks, boolean expected) {
            var a = assessment(AssessmentStatus.COMPLETED, 100, 40);

            assertThat(a.isPass(new BigDecimal(marks))).isEqualTo(expected);
        }

        @Test
        @DisplayName("a null mark is not a pass")
        void nullIsNotPass() {
            assertThat(assessment(AssessmentStatus.COMPLETED, 100, 40).isPass(null)).isFalse();
        }
    }

    @Nested
    @DisplayName("Percentage")
    class Percentage {

        @ParameterizedTest(name = "{0}/{1} -> {2}%")
        @CsvSource({
                "50,  100, 50.00",
                "75,  100, 75.00",
                "30,   40, 75.00",
                "1,     3, 33.33",
                "0,   100,  0.00",
        })
        void computes(String marks, int total, String expected) {
            assertThat(AssessmentResult.percentageOf(new BigDecimal(marks), total))
                    .isEqualByComparingTo(new BigDecimal(expected));
        }

        @Test
        @DisplayName("total_marks = 0 yields 0.00, not a divide-by-zero")
        void zeroTotal() {
            // Nothing in the schema stops an assessment being created with
            // total_marks = 0.
            assertThat(AssessmentResult.percentageOf(new BigDecimal("5"), 0))
                    .isEqualByComparingTo(BigDecimal.ZERO);
        }

        @Test
        @DisplayName("a null mark yields 0.00")
        void nullMarks() {
            assertThat(AssessmentResult.percentageOf(null, 100))
                    .isEqualByComparingTo(BigDecimal.ZERO);
        }
    }

    @Nested
    @DisplayName("Which results count toward averages")
    class Averages {

        @ParameterizedTest(name = "{0} counts")
        @EnumSource(value = ResultStatus.class, names = {"PASS", "FAIL"})
        void counted(ResultStatus status) {
            assertThat(status.countsTowardAverage()).isTrue();
        }

        @ParameterizedTest(name = "{0} is excluded")
        @EnumSource(value = ResultStatus.class, names = {"ABSENT", "EXEMPTED"})
        @DisplayName("absent and exempted are excluded, so they do not drag the average down")
        void excluded(ResultStatus status) {
            assertThat(status.countsTowardAverage()).isFalse();
        }
    }

    @Nested
    @DisplayName("Result recalculation")
    class Recalculation {

        private static AssessmentResult result(Assessment a, String marks, boolean absent) {
            AssessmentResult r = new AssessmentResult();
            r.setAssessment(a);
            r.setMarksObtained(new BigDecimal(marks));
            r.setAbsent(absent);
            return r;
        }

        @Test
        @DisplayName("derives percentage and pass/fail together")
        void derivesBoth() {
            var r = result(assessment(AssessmentStatus.COMPLETED, 100, 40), "75", false);
            r.recalculate();

            assertThat(r.getPercentage()).isEqualByComparingTo(new BigDecimal("75.00"));
            assertThat(r.getResultStatus()).isEqualTo(ResultStatus.PASS);
        }

        @Test
        @DisplayName("a mark below the threshold is a fail")
        void fails() {
            var r = result(assessment(AssessmentStatus.COMPLETED, 100, 40), "35", false);
            r.recalculate();

            assertThat(r.getResultStatus()).isEqualTo(ResultStatus.FAIL);
        }

        @Test
        @DisplayName("the absent flag wins over the mark")
        void absentWins() {
            var r = result(assessment(AssessmentStatus.COMPLETED, 100, 40), "90", true);
            r.recalculate();

            assertThat(r.getResultStatus()).isEqualTo(ResultStatus.ABSENT);
        }

        @Test
        @DisplayName("exempted is never overwritten by the threshold")
        void exemptedIsSticky() {
            // Exemption is an administrative decision; recalculating a mark must
            // not silently turn it into a fail.
            var r = result(assessment(AssessmentStatus.COMPLETED, 100, 40), "0", false);
            r.setResultStatus(ResultStatus.EXEMPTED);
            r.recalculate();

            assertThat(r.getResultStatus()).isEqualTo(ResultStatus.EXEMPTED);
        }
    }
}
