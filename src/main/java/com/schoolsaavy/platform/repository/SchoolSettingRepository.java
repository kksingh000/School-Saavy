package com.schoolsaavy.platform.repository;

import com.schoolsaavy.platform.domain.SchoolSetting;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

/**
 * {@code school_settings}.
 *
 * <p>{@code key} is a reserved word in MySQL, so the JPQL below refers to the
 * mapped field name {@code key} while the entity supplies the back-ticked column.
 */
public interface SchoolSettingRepository extends JpaRepository<SchoolSetting, Long> {

    @Query("select s from SchoolSetting s where s.school.id = :schoolId order by s.category asc, s.key asc")
    List<SchoolSetting> findAllForSchool(@Param("schoolId") Long schoolId);

    @Query("select s from SchoolSetting s where s.school.id = :schoolId and s.key = :key")
    Optional<SchoolSetting> findBySchoolIdAndKey(@Param("schoolId") Long schoolId,
                                                 @Param("key") String key);

    /**
     * Active settings only — matching the {@code getSetting()} helper, which adds
     * {@code where('is_active', true)}.
     *
     * <p>Note the asymmetry in the source: {@code getSetting()} filters on
     * {@code is_active} but the controller's list endpoints do not, so a
     * deactivated setting is still visible in the settings UI while reading as
     * absent to code. Preserved.
     */
    @Query("""
           select s from SchoolSetting s
           where s.school.id = :schoolId and s.key = :key and s.active = true
           """)
    Optional<SchoolSetting> findActiveBySchoolIdAndKey(@Param("schoolId") Long schoolId,
                                                       @Param("key") String key);

    @Query("""
           select s from SchoolSetting s
           where s.school.id = :schoolId and s.category = :category and s.active = true
           order by s.key asc
           """)
    List<SchoolSetting> findActiveByCategory(@Param("schoolId") Long schoolId,
                                             @Param("category") String category);

    @Modifying
    @Query("delete from SchoolSetting s where s.school.id = :schoolId and s.key = :key")
    int deleteBySchoolIdAndKey(@Param("schoolId") Long schoolId, @Param("key") String key);
}
