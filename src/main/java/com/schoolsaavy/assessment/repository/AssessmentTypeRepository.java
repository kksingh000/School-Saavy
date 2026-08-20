package com.schoolsaavy.assessment.repository;

import com.schoolsaavy.assessment.domain.AssessmentType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

/** {@code assessment_types}. */
public interface AssessmentTypeRepository extends JpaRepository<AssessmentType, Long> {

    List<AssessmentType> findBySchoolIdOrderBySortOrderAscNameAsc(Long schoolId);

    List<AssessmentType> findBySchoolIdAndActiveTrueOrderBySortOrderAscNameAsc(Long schoolId);

    /** Types that feed the final grade — the gradebook components endpoint. */
    List<AssessmentType> findBySchoolIdAndActiveTrueAndGradebookComponentTrueOrderBySortOrderAsc(
            Long schoolId);

    Optional<AssessmentType> findByIdAndSchoolId(Long id, Long schoolId);

    /** Guards the {@code (school_id, name)} unique constraint. */
    @Query("""
           select count(t) > 0 from AssessmentType t
           where t.school.id = :schoolId and t.name = :name
             and (:excludeId is null or t.id <> :excludeId)
           """)
    boolean existsByName(@Param("schoolId") Long schoolId,
                         @Param("name") String name,
                         @Param("excludeId") Long excludeId);

    /** Whether any assessment references this type — blocks deletion. */
    @Query("select count(a) > 0 from Assessment a where a.assessmentType.id = :typeId")
    boolean hasAssessments(@Param("typeId") Long typeId);
}
