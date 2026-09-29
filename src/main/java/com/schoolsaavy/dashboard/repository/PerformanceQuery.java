package com.schoolsaavy.dashboard.repository;

import com.schoolsaavy.identity.domain.Student;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * Per-student performance aggregates.
 *
 * <p>Distinct from {@code StudentPerformanceQuery} in the promotion package, which
 * answers the same shape of question over a whole <em>academic year</em> for a
 * promotion decision. These are calendar-month windows for a report card. Keeping
 * them apart means neither can be changed for the other's benefit by accident —
 * shifting the promotion definition of attendance to suit a chart would quietly
 * change who gets held back.
 */
public interface PerformanceQuery extends JpaRepository<Student, Long> {

    /**
     * Present and absent day counts in a window.
     *
     * <p>{@code late} counts as present, consistent with every other attendance
     * figure in the application.
     */
    @Query("""
           select
             sum(case when a.status in (com.schoolsaavy.attendance.domain.AttendanceStatus.PRESENT,
                                        com.schoolsaavy.attendance.domain.AttendanceStatus.LATE)
                      then 1 else 0 end) as present,
             sum(case when a.status = com.schoolsaavy.attendance.domain.AttendanceStatus.ABSENT
                      then 1 else 0 end) as absent
           from Attendance a
           where a.student.id = :studentId and a.date between :from and :to
           """)
    AttendanceSummary attendanceFor(@Param("studentId") Long studentId,
                                    @Param("from") LocalDate from,
                                    @Param("to") LocalDate to);

    interface AttendanceSummary {
        Long getPresent();

        Long getAbsent();
    }

    /**
     * Assignment activity in a window, keyed on the assignment's due date.
     *
     * <p>{@code assigned} counts assignments due in the window; {@code submitted}
     * and {@code graded} count this student's submissions against them. Zero-mark
     * assignments are excluded from the average for the reason given in D-052.
     *
     * <p><b>A66.</b> There is no soft-delete filter because {@code assignments}
     * has no {@code deleted_at} column. One was written here and prevented the
     * application from starting — Hibernate validates JPQL at
     * {@code SessionFactory} build time, not on first use.
     */
    @Query("""
           select
             count(distinct a.id) as assigned,
             count(distinct s.id) as submitted,
             sum(case when s.status = com.schoolsaavy.assignment.domain.SubmissionStatus.GRADED
                      then 1 else 0 end) as graded,
             round(avg(case when s.marksObtained is not null and a.maxMarks > 0
                            then (s.marksObtained * 100.0) / a.maxMarks end), 2) as averagePercentage
           from Assignment a
           left join AssignmentSubmission s
                on s.assignment.id = a.id and s.student.id = :studentId
           where a.dueDate between :from and :to
             and exists (
               select 1 from ClassStudent cs
               where cs.classRoom.id = a.classRoom.id
                 and cs.student.id = :studentId
                 and cs.active = true)
           """)
    AssignmentSummary assignmentsFor(@Param("studentId") Long studentId,
                                     @Param("from") LocalDate from,
                                     @Param("to") LocalDate to);

    interface AssignmentSummary {
        Long getAssigned();

        Long getSubmitted();

        Long getGraded();

        BigDecimal getAveragePercentage();
    }

    /** Mean assessment percentage in a window, by assessment date. */
    @Query("""
           select round(avg(r.percentage), 2)
           from AssessmentResult r
           where r.student.id = :studentId
             and r.percentage is not null
             and r.assessment.assessmentDate between :from and :to
           """)
    BigDecimal assessmentAverageFor(@Param("studentId") Long studentId,
                                    @Param("from") LocalDate from,
                                    @Param("to") LocalDate to);

    /**
     * Every classmate's mean assessment percentage, for ranking.
     *
     * <p>Values only, no names — the caller computes a rank and a class mean and
     * must not be able to attribute a score to a particular child.
     */
    @Query("""
           select round(avg(r.percentage), 2)
           from AssessmentResult r
           where r.percentage is not null
             and r.assessment.assessmentDate between :from and :to
             and exists (
               select 1 from ClassStudent cs
               where cs.student.id = r.student.id
                 and cs.classRoom.id = :classId
                 and cs.active = true)
           group by r.student.id
           """)
    List<BigDecimal> assessmentAveragesForClass(@Param("classId") Long classId,
                                                @Param("from") LocalDate from,
                                                @Param("to") LocalDate to);

    /**
     * Per-student figures for a whole class.
     *
     * <p>Admin-facing, so names are included: an administrator reviewing a class
     * needs to see who is struggling.
     */
    @Query("""
           select st.id as studentId,
                  concat(st.firstName, ' ', st.lastName) as studentName,
                  (select round((sum(case when a.status in
                            (com.schoolsaavy.attendance.domain.AttendanceStatus.PRESENT,
                             com.schoolsaavy.attendance.domain.AttendanceStatus.LATE)
                          then 1.0 else 0.0 end) * 100.0) / nullif(count(a), 0), 2)
                   from Attendance a
                   where a.student.id = st.id and a.date between :from and :to)
                      as attendancePercentage,
                  (select round(avg(r.percentage), 2)
                   from AssessmentResult r
                   where r.student.id = st.id
                     and r.percentage is not null
                     and r.assessment.assessmentDate between :from and :to)
                      as assessmentAverage
           from ClassStudent cs
           join cs.student st
           where cs.classRoom.id = :classId
             and cs.active = true
             and st.deletedAt is null
           order by cs.rollNumber asc, st.id asc
           """)
    List<ClassPerformanceRow> classPerformance(@Param("classId") Long classId,
                                               @Param("from") LocalDate from,
                                               @Param("to") LocalDate to);

    interface ClassPerformanceRow {
        Long getStudentId();

        String getStudentName();

        BigDecimal getAttendancePercentage();

        BigDecimal getAssessmentAverage();
    }
}
