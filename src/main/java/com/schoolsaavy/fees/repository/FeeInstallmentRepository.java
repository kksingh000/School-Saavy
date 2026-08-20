package com.schoolsaavy.fees.repository;

import com.schoolsaavy.fees.domain.FeeInstallment;
import com.schoolsaavy.fees.domain.InstallmentStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** {@code fee_installments}. */
public interface FeeInstallmentRepository extends JpaRepository<FeeInstallment, Long> {

    List<FeeInstallment> findByStudentFeePlanIdOrderByDueDateAsc(Long planId);

    @EntityGraph(attributePaths = {"studentFeePlan", "studentFeePlan.student", "component"})
    Page<FeeInstallment> findBySchoolId(Long schoolId, Pageable pageable);

    /**
     * Outstanding installments for a student, oldest first — the allocation order.
     *
     * <p>Locked {@code FOR UPDATE}: two payments recorded for the same student
     * concurrently would otherwise both read the same {@code paid_amount} and
     * over-credit the installment. The source takes no lock at all (D-006).
     *
     * <p>Scoped by {@code school_id} as well as {@code student_id} — the source
     * filtered on student alone, relying on the id being globally unique (A10).
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
           select i from FeeInstallment i
           where i.school.id = :schoolId
             and i.studentFeePlan.student.id = :studentId
             and i.status in (com.schoolsaavy.fees.domain.InstallmentStatus.PENDING,
                              com.schoolsaavy.fees.domain.InstallmentStatus.OVERDUE)
           order by i.dueDate asc, i.id asc
           """)
    List<FeeInstallment> lockOutstandingForStudent(@Param("schoolId") Long schoolId,
                                                   @Param("studentId") Long studentId);

    /** Unlocked equivalent, for read-only views. */
    @EntityGraph(attributePaths = {"component", "studentFeePlan"})
    @Query("""
           select i from FeeInstallment i
           where i.school.id = :schoolId
             and i.studentFeePlan.student.id = :studentId
             and i.status in (com.schoolsaavy.fees.domain.InstallmentStatus.PENDING,
                              com.schoolsaavy.fees.domain.InstallmentStatus.OVERDUE)
           order by i.dueDate asc
           """)
    List<FeeInstallment> findOutstandingForStudent(@Param("schoolId") Long schoolId,
                                                   @Param("studentId") Long studentId);

    /**
     * Every outstanding installment in a school, optionally narrowed to a class or
     * academic year — the input to the consolidated dues view.
     *
     * <p>Both filters are optional and applied with the {@code :param is null}
     * idiom rather than assembled dynamically, so the statement stays a single
     * prepared query the database can cache.
     *
     * <p>The class filter matches the source: a student's <em>active</em>
     * enrolment, not the class recorded on the fee structure. A student moved
     * mid-year is billed under the structure they started on but appears in dues
     * for the class they now sit in.
     */
    @EntityGraph(attributePaths = {"studentFeePlan", "studentFeePlan.student", "component",
            "component.masterComponent"})
    @Query("""
           select i from FeeInstallment i
           where i.school.id = :schoolId
             and i.status in (com.schoolsaavy.fees.domain.InstallmentStatus.PENDING,
                              com.schoolsaavy.fees.domain.InstallmentStatus.OVERDUE)
             and (:academicYearId is null
                  or i.studentFeePlan.feeStructure.academicYear.id = :academicYearId)
             and (:classId is null or exists (
                   select 1 from ClassStudent cs
                   where cs.student.id = i.studentFeePlan.student.id
                     and cs.classRoom.id = :classId
                     and cs.active = true))
           order by i.studentFeePlan.student.id asc, i.dueDate asc
           """)
    List<FeeInstallment> findOutstandingForSchool(@Param("schoolId") Long schoolId,
                                                  @Param("classId") Long classId,
                                                  @Param("academicYearId") Long academicYearId);

    /** Installments falling due on a given date — backs the reminder jobs. */
    @EntityGraph(attributePaths = {"studentFeePlan", "studentFeePlan.student", "component"})
    @Query("""
           select i from FeeInstallment i
           where i.dueDate = :dueDate
             and i.status in (com.schoolsaavy.fees.domain.InstallmentStatus.PENDING,
                              com.schoolsaavy.fees.domain.InstallmentStatus.OVERDUE)
           order by i.school.id asc
           """)
    List<FeeInstallment> findDueOn(@Param("dueDate") LocalDate dueDate);

    /** Unpaid installments past their due date — backs the overdue sweep. */
    @EntityGraph(attributePaths = {"studentFeePlan", "studentFeePlan.student"})
    @Query("""
           select i from FeeInstallment i
           where i.dueDate between :from and :to
             and i.status in (com.schoolsaavy.fees.domain.InstallmentStatus.PENDING,
                              com.schoolsaavy.fees.domain.InstallmentStatus.OVERDUE)
             and i.paidAmount < i.amount
           order by i.dueDate asc
           """)
    List<FeeInstallment> findOverdueBetween(@Param("from") LocalDate from, @Param("to") LocalDate to);

    /**
     * Flags newly-overdue installments in one statement.
     *
     * <p>A bulk update rather than a loop: this runs across every school nightly,
     * and loading each row to flip a flag would be needless.
     */
    @Modifying
    @Query("""
           update FeeInstallment i
           set i.status = com.schoolsaavy.fees.domain.InstallmentStatus.OVERDUE
           where i.status = com.schoolsaavy.fees.domain.InstallmentStatus.PENDING
             and i.dueDate < :asOf
           """)
    int markOverdue(@Param("asOf") LocalDate asOf);

    @Modifying
    @Query("delete from FeeInstallment i where i.studentFeePlan.id = :planId")
    int deleteByStudentFeePlanId(@Param("planId") Long planId);

    /** Totals for a student's fee summary. */
    @Query("""
           select coalesce(sum(i.amount), 0) as totalBilled,
                  coalesce(sum(i.paidAmount), 0) as totalPaid
           from FeeInstallment i
           where i.school.id = :schoolId and i.studentFeePlan.student.id = :studentId
           """)
    Totals totalsForStudent(@Param("schoolId") Long schoolId, @Param("studentId") Long studentId);

    long countByStudentFeePlanIdAndStatus(Long planId, InstallmentStatus status);

    interface Totals {
        BigDecimal getTotalBilled();

        BigDecimal getTotalPaid();
    }
}
