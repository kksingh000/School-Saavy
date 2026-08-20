package com.schoolsaavy.promotion.repository;

import com.schoolsaavy.promotion.domain.PromotionStatus;
import com.schoolsaavy.promotion.domain.StudentPromotion;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

/** {@code student_promotions}. */
public interface StudentPromotionRepository extends JpaRepository<StudentPromotion, Long> {

    @EntityGraph(attributePaths = {"student", "fromClass", "toClass", "evaluatedBy", "approvedBy"})
    @Query("""
           select p from StudentPromotion p
           where p.id = :id and p.school.id = :schoolId and p.deletedAt is null
           """)
    Optional<StudentPromotion> findByIdAndSchoolId(@Param("id") Long id,
                                                   @Param("schoolId") Long schoolId);

    /**
     * The unique key {@code (student_id, academic_year_id)}.
     *
     * <p>Re-evaluating a student updates this row rather than adding a second
     * verdict for the same year.
     */
    @Query("""
           select p from StudentPromotion p
           where p.student.id = :studentId
             and p.academicYear.id = :academicYearId
             and p.deletedAt is null
           """)
    Optional<StudentPromotion> findForStudentAndYear(@Param("studentId") Long studentId,
                                                     @Param("academicYearId") Long academicYearId);

    @EntityGraph(attributePaths = {"student", "fromClass", "toClass"})
    @Query("""
           select p from StudentPromotion p
           where p.school.id = :schoolId
             and p.academicYear.id = :academicYearId
             and p.deletedAt is null
             and (:status is null or p.promotionStatus = :status)
             and (:classId is null or p.fromClass.id = :classId)
           order by p.fromClass.id asc, p.student.id asc
           """)
    Page<StudentPromotion> search(@Param("schoolId") Long schoolId,
                                  @Param("academicYearId") Long academicYearId,
                                  @Param("status") PromotionStatus status,
                                  @Param("classId") Long classId,
                                  Pageable pageable);

    /** Counts per status, for the statistics endpoint. */
    @Query("""
           select p.promotionStatus as status, count(p) as total
           from StudentPromotion p
           where p.school.id = :schoolId
             and p.academicYear.id = :academicYearId
             and p.deletedAt is null
           group by p.promotionStatus
           """)
    List<StatusCount> countByStatus(@Param("schoolId") Long schoolId,
                                    @Param("academicYearId") Long academicYearId);

    /**
     * Promotions that move a student, ready to apply to enrolments.
     *
     * <p>Only decided, class-changing outcomes: a pending or failed row has nothing
     * to apply, and a promotion with no destination cannot be enacted.
     */
    @EntityGraph(attributePaths = {"student", "fromClass", "toClass"})
    @Query("""
           select p from StudentPromotion p
           where p.school.id = :schoolId
             and p.academicYear.id = :academicYearId
             and p.deletedAt is null
             and p.toClass is not null
             and p.promotionStatus in (
                   com.schoolsaavy.promotion.domain.PromotionStatus.PROMOTED,
                   com.schoolsaavy.promotion.domain.PromotionStatus.CONDITIONALLY_PROMOTED)
           order by p.id asc
           """)
    List<StudentPromotion> findApplicable(@Param("schoolId") Long schoolId,
                                          @Param("academicYearId") Long academicYearId);

    long countBySchoolIdAndAcademicYearIdAndDeletedAtIsNull(Long schoolId, Long academicYearId);

    interface StatusCount {
        PromotionStatus getStatus();

        Long getTotal();
    }
}
