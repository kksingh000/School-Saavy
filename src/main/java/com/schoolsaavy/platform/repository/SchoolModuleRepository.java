package com.schoolsaavy.platform.repository;

import com.schoolsaavy.platform.domain.SchoolModule;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

/** {@code school_modules} — per-school feature grants. */
public interface SchoolModuleRepository extends JpaRepository<SchoolModule, Long> {

    @EntityGraph(attributePaths = {"module"})
    List<SchoolModule> findBySchoolId(Long schoolId);

    Optional<SchoolModule> findBySchoolIdAndModuleId(Long schoolId, Long moduleId);

    /**
     * The access check behind {@code BaseController::checkModuleAccess($slug)}.
     *
     * <p>Tests {@code status = 'active'} <strong>only</strong>. The source does not
     * compare {@code expires_at} to today, so a lapsed grant keeps working until
     * something flips its status — and nothing does. Preserved deliberately;
     * see {@link SchoolModule} and the open item in MIGRATION-MATRIX.md.
     */
    @Query("""
           select count(sm) > 0 from SchoolModule sm
           where sm.school.id = :schoolId
             and sm.module.slug = :slug
             and sm.status = com.schoolsaavy.platform.domain.SchoolModule.Status.ACTIVE
           """)
    boolean hasActiveModule(@Param("schoolId") Long schoolId, @Param("slug") String slug);

    /** How many modules a school currently holds. */
    @Query("""
           select count(m) from SchoolModule m
           where m.school.id = :schoolId
             and m.status = com.schoolsaavy.platform.domain.SchoolModule.Status.ACTIVE
           """)
    long countActiveForSchool(@Param("schoolId") Long schoolId);
}
