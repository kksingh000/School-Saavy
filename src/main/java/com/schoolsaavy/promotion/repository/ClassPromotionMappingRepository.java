package com.schoolsaavy.promotion.repository;

import com.schoolsaavy.promotion.domain.ClassPromotionMapping;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

/** {@code class_promotion_mappings}. */
public interface ClassPromotionMappingRepository extends JpaRepository<ClassPromotionMapping, Long> {

    @EntityGraph(attributePaths = {"fromClass", "toClass"})
    @Query("""
           select m from ClassPromotionMapping m
           where m.school.id = :schoolId and m.active = true
           order by m.fromClass.id asc, m.promotionOrder asc, m.id asc
           """)
    List<ClassPromotionMapping> findActiveForSchool(@Param("schoolId") Long schoolId);

    /**
     * Where a class promotes to.
     *
     * <p>Takes the lowest {@code promotion_order}, then the lowest id. The schema
     * permits several active mappings from one class and defaults every order to 1
     * (A48), so the id tie-break is what makes this deterministic rather than
     * dependent on what the database happens to return first.
     */
    @EntityGraph(attributePaths = {"toClass"})
    @Query("""
           select m from ClassPromotionMapping m
           where m.school.id = :schoolId
             and m.fromClass.id = :fromClassId
             and m.active = true
           order by m.promotionOrder asc, m.id asc
           limit 1
           """)
    Optional<ClassPromotionMapping> findDestination(@Param("schoolId") Long schoolId,
                                                    @Param("fromClassId") Long fromClassId);

    /** All active destinations for a class, when several are configured. */
    @EntityGraph(attributePaths = {"toClass"})
    @Query("""
           select m from ClassPromotionMapping m
           where m.school.id = :schoolId
             and m.fromClass.id = :fromClassId
             and m.active = true
           order by m.promotionOrder asc, m.id asc
           """)
    List<ClassPromotionMapping> findDestinations(@Param("schoolId") Long schoolId,
                                                 @Param("fromClassId") Long fromClassId);
}
