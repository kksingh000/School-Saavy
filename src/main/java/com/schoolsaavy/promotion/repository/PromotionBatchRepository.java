package com.schoolsaavy.promotion.repository;

import com.schoolsaavy.promotion.domain.PromotionBatch;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

/** {@code promotion_batches}. */
public interface PromotionBatchRepository extends JpaRepository<PromotionBatch, Long> {

    @EntityGraph(attributePaths = {"createdBy", "processedBy", "academicYear"})
    @Query("""
           select b from PromotionBatch b
           where b.id = :id and b.school.id = :schoolId and b.deletedAt is null
           """)
    Optional<PromotionBatch> findByIdAndSchoolId(@Param("id") Long id,
                                                 @Param("schoolId") Long schoolId);

    @EntityGraph(attributePaths = {"createdBy", "processedBy"})
    @Query("""
           select b from PromotionBatch b
           where b.school.id = :schoolId
             and b.academicYear.id = :academicYearId
             and b.deletedAt is null
           order by b.createdAt desc, b.id desc
           """)
    Page<PromotionBatch> findForYear(@Param("schoolId") Long schoolId,
                                     @Param("academicYearId") Long academicYearId,
                                     Pageable pageable);

    /**
     * Whether a run is already under way for a year.
     *
     * <p>Two concurrent batches over the same students would each write to the same
     * {@code student_promotions} rows, so the service refuses to start a second.
     * The source has no such guard (A49).
     */
    @Query("""
           select count(b) > 0 from PromotionBatch b
           where b.school.id = :schoolId
             and b.academicYear.id = :academicYearId
             and b.deletedAt is null
             and b.status in (com.schoolsaavy.promotion.domain.BatchStatus.QUEUED,
                              com.schoolsaavy.promotion.domain.BatchStatus.PROCESSING)
           """)
    boolean hasRunInProgress(@Param("schoolId") Long schoolId,
                             @Param("academicYearId") Long academicYearId);
}
