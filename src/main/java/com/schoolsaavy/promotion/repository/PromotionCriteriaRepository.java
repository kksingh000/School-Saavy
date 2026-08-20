package com.schoolsaavy.promotion.repository;

import com.schoolsaavy.promotion.domain.PromotionCriteria;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

/** {@code promotion_criteria}. */
public interface PromotionCriteriaRepository extends JpaRepository<PromotionCriteria, Long> {

    @EntityGraph(attributePaths = {"fromClass", "toClass", "academicYear"})
    @Query("""
           select c from PromotionCriteria c
           where c.id = :id and c.school.id = :schoolId and c.deletedAt is null
           """)
    Optional<PromotionCriteria> findByIdAndSchoolId(@Param("id") Long id,
                                                    @Param("schoolId") Long schoolId);

    /**
     * The criteria governing one class in one year — the unique key.
     *
     * <p>Filtered to active rows: a deactivated criteria row should not silently
     * decide anyone's promotion.
     */
    @EntityGraph(attributePaths = {"fromClass", "toClass"})
    @Query("""
           select c from PromotionCriteria c
           where c.school.id = :schoolId
             and c.fromClass.id = :classId
             and c.academicYear.id = :academicYearId
             and c.active = true
             and c.deletedAt is null
           """)
    Optional<PromotionCriteria> findForClass(@Param("schoolId") Long schoolId,
                                             @Param("classId") Long classId,
                                             @Param("academicYearId") Long academicYearId);

    @EntityGraph(attributePaths = {"fromClass", "toClass"})
    @Query("""
           select c from PromotionCriteria c
           where c.school.id = :schoolId
             and c.academicYear.id = :academicYearId
             and c.deletedAt is null
           order by c.fromClass.id asc
           """)
    Page<PromotionCriteria> findForYear(@Param("schoolId") Long schoolId,
                                        @Param("academicYearId") Long academicYearId,
                                        Pageable pageable);

    /** How many classes have criteria configured — the readiness check. */
    @Query("""
           select count(c) from PromotionCriteria c
           where c.school.id = :schoolId
             and c.academicYear.id = :academicYearId
             and c.active = true
             and c.deletedAt is null
           """)
    long countActiveForYear(@Param("schoolId") Long schoolId,
                            @Param("academicYearId") Long academicYearId);
}
