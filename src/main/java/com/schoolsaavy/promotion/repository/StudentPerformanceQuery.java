package com.schoolsaavy.promotion.repository;

import com.schoolsaavy.identity.domain.Student;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * The three figures a promotion decision rests on.
 *
 * <p>Each is one aggregate query rather than loading rows and averaging in
 * memory, which is what the source does — it fetches every graded submission and
 * every result per student, then loops. Over a whole school that is thousands of
 * rows per student.
 *
 * <p>It extends {@code JpaRepository<Student, Long>} to give Spring Data a managed
 * type to attach these to; it is a query port, not a student repository.
 */
public interface StudentPerformanceQuery extends JpaRepository<Student, Long> {

    /**
     * Attendance as a percentage of recorded days in the year.
     *
     * <p>{@code present} and {@code late} count as attended; everything else,
     * including {@code excused} and {@code leave}, does not. That matches the
     * definition used by the attendance module and the low-attendance alerts, so
     * the figure a parent sees in one place matches the other.
     *
     * <p>Returns null when nothing was recorded — the caller decides whether that
     * means zero. Dividing by no days would otherwise report 0%, which is
     * indistinguishable from a student who attended nothing.
     */
    @Query("""
           select case when count(a) = 0 then null else
             round(
               (sum(case when a.status in (com.schoolsaavy.attendance.domain.AttendanceStatus.PRESENT,
                                           com.schoolsaavy.attendance.domain.AttendanceStatus.LATE)
                         then 1.0 else 0.0 end) * 100.0) / count(a), 2)
           end
           from Attendance a
           where a.student.id = :studentId
             and a.date between :from and :to
           """)
    BigDecimal attendancePercentage(@Param("studentId") Long studentId,
                                    @Param("from") LocalDate from,
                                    @Param("to") LocalDate to);

    /**
     * Mean percentage across graded assignment submissions in the year.
     *
     * <p>Submissions whose assignment has {@code max_marks <= 0} are excluded
     * rather than counted as zero — the source guards the division the same way,
     * but then divides by the <em>unfiltered</em> count, so a single zero-mark
     * assignment silently drags every other average down (A50). Excluded here.
     */
    @Query("""
           select round(avg((s.marksObtained * 100.0) / s.assignment.maxMarks), 2)
           from AssignmentSubmission s
           where s.student.id = :studentId
             and s.assignment.academicYear.id = :academicYearId
             and s.status = com.schoolsaavy.assignment.domain.SubmissionStatus.GRADED
             and s.marksObtained is not null
             and s.assignment.maxMarks > 0
           """)
    BigDecimal assignmentAverage(@Param("studentId") Long studentId,
                                 @Param("academicYearId") Long academicYearId);

    /** Mean of the stored percentages across assessment results in the year. */
    @Query("""
           select round(avg(r.percentage), 2)
           from AssessmentResult r
           where r.student.id = :studentId
             and r.assessment.academicYearRef.id = :academicYearId
             and r.percentage is not null
           """)
    BigDecimal assessmentAverage(@Param("studentId") Long studentId,
                                 @Param("academicYearId") Long academicYearId);
}
