package com.schoolsaavy.monitoring.repository;

import com.schoolsaavy.monitoring.domain.AccessResult;
import com.schoolsaavy.monitoring.domain.CameraAccessLog;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * {@code camera_access_logs} — the audit trail.
 *
 * <p>The table has no {@code school_id}; tenancy comes through the camera, so
 * every school-scoped query joins rather than trusting the parent's own school.
 */
public interface CameraAccessLogRepository extends JpaRepository<CameraAccessLog, Long> {

    /** A parent's own open session — what the end-session endpoint closes. */
    @Query("""
           select l from CameraAccessLog l
           where l.id = :id and l.parent.id = :parentId and l.accessEndTime is null
           """)
    Optional<CameraAccessLog> findOpenSession(@Param("id") Long id, @Param("parentId") Long parentId);

    @EntityGraph(attributePaths = {"camera", "parent", "student"})
    @Query("""
           select l from CameraAccessLog l
           where l.camera.school.id = :schoolId
             and (:cameraId is null or l.camera.id = :cameraId)
             and (:parentId is null or l.parent.id = :parentId)
             and (:result is null or l.accessResult = :result)
             and (:from is null or l.accessStartTime >= :from)
             and (:to is null or l.accessStartTime <= :to)
           order by l.accessStartTime desc, l.id desc
           """)
    Page<CameraAccessLog> search(@Param("schoolId") Long schoolId,
                                 @Param("cameraId") Long cameraId,
                                 @Param("parentId") Long parentId,
                                 @Param("result") AccessResult result,
                                 @Param("from") LocalDateTime from,
                                 @Param("to") LocalDateTime to,
                                 Pageable pageable);

    /**
     * Sessions left open past a cut-off.
     *
     * <p>The source never closes an abandoned session: a parent who closes the app
     * without calling the end-session endpoint leaves a row with a null
     * {@code access_end_time} forever, so viewing-duration reports understate every
     * such session as zero (A41). This backs the sweep that closes them.
     */
    @Query("""
           select l from CameraAccessLog l
           where l.accessEndTime is null and l.accessStartTime < :cutoff
           order by l.accessStartTime asc
           """)
    List<CameraAccessLog> findAbandonedBefore(@Param("cutoff") LocalDateTime cutoff);

    long countByCameraIdAndAccessResult(Long cameraId, AccessResult result);

    /** Totals for the access-statistics endpoint. */
    @Query("""
           select count(l) as sessions,
                  coalesce(sum(l.durationSeconds), 0) as totalSeconds,
                  count(distinct l.parent.id) as viewers
           from CameraAccessLog l
           where l.camera.school.id = :schoolId
             and l.accessResult = com.schoolsaavy.monitoring.domain.AccessResult.SUCCESS
             and (:from is null or l.accessStartTime >= :from)
             and (:to is null or l.accessStartTime <= :to)
           """)
    AccessTotals totalsFor(@Param("schoolId") Long schoolId,
                           @Param("from") LocalDateTime from,
                           @Param("to") LocalDateTime to);

    interface AccessTotals {
        Long getSessions();

        Long getTotalSeconds();

        Long getViewers();
    }
}
