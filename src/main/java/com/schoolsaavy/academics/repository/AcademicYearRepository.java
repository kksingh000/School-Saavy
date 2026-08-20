package com.schoolsaavy.academics.repository;

import com.schoolsaavy.academics.domain.AcademicYear;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

/** {@code academic_years}. Full lifecycle management arrives with Module 3. */
public interface AcademicYearRepository extends JpaRepository<AcademicYear, Long> {

    /**
     * Reproduces {@code AcademicYear::forSchool($id)->current()->active()->first()}
     * from the {@code InjectSchoolData} middleware.
     *
     * <p>{@code is_current} and {@code status} are independent columns, so a year
     * flagged current while sitting in {@code promotion_period} matches nothing
     * here and the request proceeds with a null academic year — the same outcome
     * as in the source.
     */
    @Query("""
           select ay from AcademicYear ay
           where ay.school.id = :schoolId
             and ay.current = true
             and ay.status = com.schoolsaavy.academics.domain.AcademicYear.Status.ACTIVE
           order by ay.id asc
           limit 1
           """)
    Optional<AcademicYear> findCurrentActiveForSchool(@Param("schoolId") Long schoolId);

    List<AcademicYear> findBySchoolIdOrderByStartDateDesc(Long schoolId);

    /**
     * Backs the login-time notification: {@code AuthController::login} warns a
     * school admin when their school has no academic year configured at all.
     */
    boolean existsBySchoolId(Long schoolId);

    /**
     * Count of promotions still awaiting a decision for a year.
     *
     * <p>Backs {@code canBeCompleted()}, which refuses to close a year while any
     * student promotion is still {@code pending}.
     *
     * <p>Native SQL so this does not drag the {@code StudentPromotion} entity —
     * which belongs to Module 9 — into Module 3.
     */
    @Query(value = """
                   SELECT COUNT(*) FROM student_promotions
                   WHERE academic_year_id = :academicYearId
                     AND promotion_status = 'pending'
                     AND deleted_at IS NULL
                   """, nativeQuery = true)
    long countPendingPromotions(@Param("academicYearId") Long academicYearId);

    /** Whether a school already uses a year label — the uniqueness guard on create. */
    @Query("""
           select count(ay) > 0 from AcademicYear ay
           where ay.school.id = :schoolId and ay.yearLabel = :yearLabel
           """)
    boolean existsBySchoolIdAndYearLabel(@Param("schoolId") Long schoolId,
                                         @Param("yearLabel") String yearLabel);

    /** Clears the current flag across a school, before setting a new one. */
    @Modifying
    @Query("update AcademicYear ay set ay.current = false where ay.school.id = :schoolId")
    int clearCurrentFlag(@Param("schoolId") Long schoolId);

    Page<AcademicYear> findBySchoolId(Long schoolId, Pageable pageable);

    /**
     * Whether the school has an academic year starting after the given one ends.
     *
     * <p>The readiness check: promotion needs somewhere to promote into, and a
     * school that has not yet created next year cannot run one.
     */
    @Query("""
           select count(y) > 0 from AcademicYear y
           where y.school.id = :schoolId and y.startDate > :after
           """)
    boolean existsLaterYear(@Param("schoolId") Long schoolId,
                            @Param("after") java.time.LocalDate after);
}
