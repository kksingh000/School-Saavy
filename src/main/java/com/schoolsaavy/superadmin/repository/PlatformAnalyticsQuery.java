package com.schoolsaavy.superadmin.repository;

import com.schoolsaavy.identity.domain.School;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * Cross-tenant aggregates for the platform operator.
 *
 * <p>Every query here spans schools deliberately. That makes this the one file in
 * the codebase where the absence of a {@code school_id} filter is correct rather
 * than a bug — which is exactly why it is isolated in its own package with its own
 * name, instead of being mixed into the tenant-scoped repositories where a missing
 * filter looks the same as a mistake.
 */
public interface PlatformAnalyticsQuery extends JpaRepository<School, Long> {

    /** Headline platform counts, in one round trip. */
    @Query("""
           select
             (select count(s) from School s where s.deletedAt is null) as totalSchools,
             (select count(s) from School s
              where s.deletedAt is null and s.active = true) as activeSchools,
             (select count(st) from Student st where st.deletedAt is null) as totalStudents,
             (select count(t) from Teacher t) as totalTeachers,
             (select count(p) from ParentProfile p) as totalParents,
             (select count(m) from SchoolModule m
              where m.status = com.schoolsaavy.platform.domain.SchoolModule.Status.ACTIVE)
                 as activeSubscriptions
           """)
    PlatformTotals platformTotals();

    interface PlatformTotals {
        Long getTotalSchools();

        Long getActiveSchools();

        Long getTotalStudents();

        Long getTotalTeachers();

        Long getTotalParents();

        Long getActiveSubscriptions();
    }

    /**
     * Size and subscription counts per school.
     *
     * <p>Correlated subqueries rather than joins: joining four one-to-many
     * relationships in one statement multiplies the rows and every count comes out
     * wrong. The subquery form is the one that produces correct numbers.
     */
    @Query("""
           select s.id as schoolId,
                  s.name as schoolName,
                  s.active as active,
                  (select count(st) from Student st
                   where st.school.id = s.id and st.deletedAt is null) as students,
                  (select count(t) from Teacher t where t.school.id = s.id) as teachers,
                  (select count(c) from ClassRoom c
                   where c.school.id = s.id and c.active = true) as classes,
                  (select count(m) from SchoolModule m
                   where m.school.id = s.id
                     and m.status = com.schoolsaavy.platform.domain.SchoolModule.Status.ACTIVE)
                      as activeModules
           from School s
           where s.deletedAt is null
           order by (select count(st) from Student st
                     where st.school.id = s.id and st.deletedAt is null) desc,
                    s.name asc
           """)
    List<SchoolTotals> perSchoolTotals();

    interface SchoolTotals {
        Long getSchoolId();

        String getSchoolName();

        Boolean getActive();

        Long getStudents();

        Long getTeachers();

        Long getClasses();

        Long getActiveModules();
    }

    /**
     * How many schools hold each module.
     *
     * <p>A left join so modules with no subscribers still appear — a module nobody
     * is paying for is precisely what this report exists to surface.
     */
    @Query("""
           select m.id as moduleId,
                  m.name as name,
                  m.slug as slug,
                  m.active as moduleActive,
                  count(sm.id) as subscribers
           from Module m
           left join SchoolModule sm on sm.module.id = m.id
                and sm.status = com.schoolsaavy.platform.domain.SchoolModule.Status.ACTIVE
           group by m.id, m.name, m.slug, m.active
           order by count(sm.id) desc, m.sortOrder asc
           """)
    List<ModuleAdoption> moduleAdoption();

    interface ModuleAdoption {
        Long getModuleId();

        String getName();

        String getSlug();

        Boolean getModuleActive();

        Long getSubscribers();
    }

    /** Platform-wide media counts and storage. */
    @Query("""
           select
             (select count(a) from GalleryAlbum a) as albums,
             (select count(m) from GalleryMedia m
              where m.type = com.schoolsaavy.media.domain.MediaType.PHOTO) as photos,
             (select count(m) from GalleryMedia m
              where m.type = com.schoolsaavy.media.domain.MediaType.VIDEO) as videos,
             (select coalesce(sum(m.fileSize), 0) from GalleryMedia m) as storageBytes
           """)
    MediaTotals mediaTotals();

    interface MediaTotals {
        Long getAlbums();

        Long getPhotos();

        Long getVideos();

        Long getStorageBytes();
    }

    /** New user accounts per calendar month since a cut-off. */
    @Query("""
           select function('date_format', u.createdAt, '%Y-%m') as month,
                  count(u) as total
           from User u
           where u.createdAt >= :since
           group by function('date_format', u.createdAt, '%Y-%m')
           order by function('date_format', u.createdAt, '%Y-%m') asc
           """)
    List<MonthlySignups> userSignupsByMonth(@Param("since") Instant since);

    interface MonthlySignups {
        String getMonth();

        Long getTotal();
    }

    /**
     * Schools ranked by mean assessment percentage.
     *
     * <p>The sample size is returned alongside, because a school with three
     * assessment results would otherwise outrank one with three thousand and the
     * reader would have no way to tell.
     */
    @Query("""
           select s.id as schoolId,
                  s.name as schoolName,
                  round(avg(r.percentage), 2) as averagePercentage,
                  count(r) as resultCount
           from AssessmentResult r
           join r.assessment a
           join a.school s
           where r.percentage is not null and s.deletedAt is null
           group by s.id, s.name
           order by avg(r.percentage) desc, count(r) desc
           """)
    List<SchoolPerformance> schoolsByAssessmentAverage();

    interface SchoolPerformance {
        Long getSchoolId();

        String getSchoolName();

        BigDecimal getAveragePercentage();

        Long getResultCount();
    }
}
