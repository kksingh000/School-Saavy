package com.schoolsaavy.dashboard.repository;

import com.schoolsaavy.identity.domain.School;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * The aggregate queries behind the admin dashboard.
 *
 * <p>Every figure is one aggregate rather than rows loaded and counted in memory.
 * The source runs the dashboard's ten blocks through Laravel's
 * {@code Concurrency::run()}, which forks PHP processes; each still issues its own
 * queries, so the parallelism papers over query cost rather than removing it.
 * Aggregates make the cost small enough that the parallelism is unnecessary.
 *
 * <p>Attached to {@link School} because Spring Data needs a managed type; it is a
 * reporting port, not a school repository.
 */
public interface DashboardQuery extends JpaRepository<School, Long> {

    // --- headline counts -----------------------------------------------------

    /**
     * The four school counts, in one round trip.
     *
     * <p>Soft-deleted students are excluded; the source counts them, so a school
     * that has withdrawn students shows a higher total than it has (A57).
     */
    @Query("""
           select
             (select count(s) from Student s
              where s.school.id = :schoolId and s.deletedAt is null) as totalStudents,
             (select count(t) from Teacher t where t.school.id = :schoolId) as totalTeachers,
             (select count(c) from ClassRoom c
              where c.school.id = :schoolId and c.active = true) as totalClasses,
             (select count(m) from SchoolModule m
              where m.school.id = :schoolId
                and m.status = com.schoolsaavy.platform.domain.SchoolModule.Status.ACTIVE) as activeModules
           """)
    SchoolCounts schoolCounts(@Param("schoolId") Long schoolId);

    interface SchoolCounts {
        Long getTotalStudents();

        Long getTotalTeachers();

        Long getTotalClasses();

        Long getActiveModules();
    }

    /**
     * Present and absent counts for one date.
     *
     * <p>{@code late} counts as present, matching the attendance module's own
     * definition — so the dashboard figure agrees with the one on the attendance
     * screen.
     */
    @Query("""
           select
             sum(case when a.status in (com.schoolsaavy.attendance.domain.AttendanceStatus.PRESENT,
                                        com.schoolsaavy.attendance.domain.AttendanceStatus.LATE)
                      then 1 else 0 end) as present,
             sum(case when a.status = com.schoolsaavy.attendance.domain.AttendanceStatus.ABSENT
                      then 1 else 0 end) as absent
           from Attendance a
           where a.school.id = :schoolId and a.date = :date
           """)
    AttendanceCounts attendanceOn(@Param("schoolId") Long schoolId, @Param("date") LocalDate date);

    interface AttendanceCounts {
        Long getPresent();

        Long getAbsent();
    }

    /** Total still owed across every student in the school. */
    @Query("""
           select coalesce(sum(i.amount - i.paidAmount), 0)
           from FeeInstallment i
           where i.school.id = :schoolId
             and i.status in (com.schoolsaavy.fees.domain.InstallmentStatus.PENDING,
                              com.schoolsaavy.fees.domain.InstallmentStatus.OVERDUE)
             and i.paidAmount < i.amount
           """)
    BigDecimal pendingFees(@Param("schoolId") Long schoolId);

    // --- charts --------------------------------------------------------------

    /**
     * Daily present/absent counts over a date range.
     *
     * <p>One grouped query rather than one per day, which is what a naive loop over
     * the range would produce. Days with no attendance recorded are simply absent
     * from the result; the service fills the gaps so the chart's x-axis is
     * continuous.
     */
    @Query("""
           select a.date as date,
                  sum(case when a.status in (com.schoolsaavy.attendance.domain.AttendanceStatus.PRESENT,
                                             com.schoolsaavy.attendance.domain.AttendanceStatus.LATE)
                           then 1 else 0 end) as present,
                  sum(case when a.status = com.schoolsaavy.attendance.domain.AttendanceStatus.ABSENT
                           then 1 else 0 end) as absent
           from Attendance a
           where a.school.id = :schoolId and a.date between :from and :to
           group by a.date
           order by a.date asc
           """)
    List<DailyAttendance> attendanceBetween(@Param("schoolId") Long schoolId,
                                            @Param("from") LocalDate from,
                                            @Param("to") LocalDate to);

    interface DailyAttendance {
        LocalDate getDate();

        Long getPresent();

        Long getAbsent();
    }

    /**
     * Fees collected and still owed, by installment due month.
     *
     * <p>Grouped on the due date rather than the payment date: the question the
     * chart answers is "how are we doing against what was billed for this month",
     * which is what a bursar is looking at.
     */
    @Query("""
           select function('date_format', i.dueDate, '%Y-%m') as month,
                  coalesce(sum(i.paidAmount), 0) as collected,
                  coalesce(sum(i.amount - i.paidAmount), 0) as pending
           from FeeInstallment i
           where i.school.id = :schoolId and i.dueDate between :from and :to
           group by function('date_format', i.dueDate, '%Y-%m')
           order by function('date_format', i.dueDate, '%Y-%m') asc
           """)
    List<MonthlyFees> feesByMonth(@Param("schoolId") Long schoolId,
                                  @Param("from") LocalDate from,
                                  @Param("to") LocalDate to);

    interface MonthlyFees {
        String getMonth();

        BigDecimal getCollected();

        BigDecimal getPending();
    }

    /** Active student headcount per class — the distribution pie. */
    @Query("""
           select c.name as label, count(cs) as total
           from ClassRoom c
           left join ClassStudent cs on cs.classRoom.id = c.id
                and cs.active = true and cs.student.deletedAt is null
           where c.school.id = :schoolId and c.active = true
           group by c.id, c.name
           order by c.gradeLevel asc, c.name asc
           """)
    List<LabelledCount> classDistribution(@Param("schoolId") Long schoolId);

    /** Mean assessment percentage per class. */
    @Query("""
           select c.name as label, round(avg(r.percentage), 2) as value
           from AssessmentResult r
           join r.assessment a
           join a.classRoom c
           where c.school.id = :schoolId
             and r.percentage is not null
             and (:academicYearId is null or a.academicYearRef.id = :academicYearId)
           group by c.id, c.name
           order by c.gradeLevel asc, c.name asc
           """)
    List<LabelledValue> performanceByClass(@Param("schoolId") Long schoolId,
                                           @Param("academicYearId") Long academicYearId);

    /** Mean assessment percentage per subject. */
    @Query("""
           select s.name as label, round(avg(r.percentage), 2) as value
           from AssessmentResult r
           join r.assessment a
           join a.subject s
           where a.school.id = :schoolId
             and r.percentage is not null
             and (:academicYearId is null or a.academicYearRef.id = :academicYearId)
           group by s.id, s.name
           order by s.name asc
           """)
    List<LabelledValue> performanceBySubject(@Param("schoolId") Long schoolId,
                                             @Param("academicYearId") Long academicYearId);

    /**
     * Assignment counts per status.
     *
     * <p><b>A66.</b> This filtered on {@code a.deletedAt is null}, but
     * {@code assignments} has no {@code deleted_at} column and {@code Assignment}
     * does not extend {@code SoftDeletableEntity}. Hibernate validates every
     * {@code @Query} when it builds the {@code SessionFactory}, so this did not
     * fail on the dashboard request — it prevented the entire application from
     * starting.
     */
    @Query("""
           select cast(a.status as string) as label, count(a) as total
           from Assignment a
           where a.school.id = :schoolId
           group by a.status
           """)
    List<LabelledCount> assignmentsByStatus(@Param("schoolId") Long schoolId);

    /** Submission counts per status, across the school. */
    @Query("""
           select cast(s.status as string) as label, count(s) as total
           from AssignmentSubmission s
           where s.assignment.school.id = :schoolId
           group by s.status
           """)
    List<LabelledCount> submissionsByStatus(@Param("schoolId") Long schoolId);

    interface LabelledCount {
        String getLabel();

        Long getTotal();
    }

    interface LabelledValue {
        String getLabel();

        BigDecimal getValue();
    }
}
