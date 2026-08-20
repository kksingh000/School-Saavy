package com.schoolsaavy.monitoring.repository;

import com.schoolsaavy.monitoring.domain.CameraPermission;
import com.schoolsaavy.monitoring.domain.RequestStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Optional;

/** {@code camera_permissions}. */
public interface CameraPermissionRepository extends JpaRepository<CameraPermission, Long> {

    @EntityGraph(attributePaths = {"camera", "parent", "student", "approvedBy"})
    @Query("""
           select p from CameraPermission p
           where p.id = :id and p.school.id = :schoolId and p.deletedAt is null
           """)
    Optional<CameraPermission> findByIdAndSchoolId(@Param("id") Long id,
                                                   @Param("schoolId") Long schoolId);

    /** The unique key {@code (camera_id, parent_id, student_id)}. */
    @Query("""
           select p from CameraPermission p
           where p.camera.id = :cameraId
             and p.parent.id = :parentId
             and p.student.id = :studentId
             and p.deletedAt is null
           """)
    Optional<CameraPermission> findGrant(@Param("cameraId") Long cameraId,
                                         @Param("parentId") Long parentId,
                                         @Param("studentId") Long studentId);

    /**
     * Whether a parent holds a live grant on a camera right now.
     *
     * <p>Every gate in one query: approved, switched on, not soft-deleted, and
     * inside the validity window. This is what {@code CameraAccessRules} consults
     * when permission enforcement is switched on.
     *
     * <p>The student is deliberately not part of the check — a parent granted
     * access to a camera holds it regardless of which child the request named.
     */
    @Query("""
           select count(p) > 0 from CameraPermission p
           where p.camera.id = :cameraId
             and p.parent.id = :parentId
             and p.school.id = :schoolId
             and p.deletedAt is null
             and p.accessGranted = true
             and p.requestStatus = com.schoolsaavy.monitoring.domain.RequestStatus.APPROVED
             and (p.accessStartTime is null or p.accessStartTime <= :at)
             and (p.accessEndTime is null or p.accessEndTime >= :at)
           """)
    boolean hasActiveGrant(@Param("schoolId") Long schoolId,
                           @Param("cameraId") Long cameraId,
                           @Param("parentId") Long parentId,
                           @Param("at") LocalDateTime at);

    @EntityGraph(attributePaths = {"camera", "parent", "student", "approvedBy"})
    @Query("""
           select p from CameraPermission p
           where p.school.id = :schoolId
             and p.deletedAt is null
             and (:status is null or p.requestStatus = :status)
             and (:cameraId is null or p.camera.id = :cameraId)
             and (:parentId is null or p.parent.id = :parentId)
           order by p.createdAt desc, p.id desc
           """)
    Page<CameraPermission> search(@Param("schoolId") Long schoolId,
                                  @Param("status") RequestStatus status,
                                  @Param("cameraId") Long cameraId,
                                  @Param("parentId") Long parentId,
                                  Pageable pageable);

    /**
     * Flags grants whose validity window has closed.
     *
     * <p>Nothing in the source ever sets {@code request_status = 'expired'}; the
     * value exists in the ENUM and is never written (A42). A bulk update rather
     * than a loop, since this runs across every school.
     *
     * <p>Note {@code CameraPermission.isActiveAt} already refuses an out-of-window
     * grant, so this sweep corrects the stored status rather than closing a hole.
     */
    @Modifying
    @Query("""
           update CameraPermission p
           set p.requestStatus = com.schoolsaavy.monitoring.domain.RequestStatus.EXPIRED,
               p.accessGranted = false
           where p.requestStatus = com.schoolsaavy.monitoring.domain.RequestStatus.APPROVED
             and p.accessEndTime is not null
             and p.accessEndTime < :at
             and p.deletedAt is null
           """)
    int markExpired(@Param("at") LocalDateTime at);

    /**
     * How many restricted cameras would become unreachable if permission
     * enforcement were switched on.
     *
     * <p>Backs the readiness check for A39. Enabling
     * {@code require-permission-for-restricted} denies every parent who has no
     * approved grant — which, if the table was never populated, is all of them.
     * This lets a school see that before flipping the switch rather than after.
     */
    @Query("""
           select count(c) from SchoolCamera c
           where c.school.id = :schoolId
             and c.deletedAt is null
             and c.privacyLevel = com.schoolsaavy.monitoring.domain.PrivacyLevel.RESTRICTED
             and not exists (
               select 1 from CameraPermission p
               where p.camera.id = c.id
                 and p.deletedAt is null
                 and p.accessGranted = true
                 and p.requestStatus = com.schoolsaavy.monitoring.domain.RequestStatus.APPROVED)
           """)
    long countRestrictedCamerasWithoutGrants(@Param("schoolId") Long schoolId);

    /** Approved, currently-active grants in a school. */
    @Query("""
           select count(p) from CameraPermission p
           where p.school.id = :schoolId
             and p.deletedAt is null
             and p.accessGranted = true
             and p.requestStatus = com.schoolsaavy.monitoring.domain.RequestStatus.APPROVED
           """)
    long countActiveGrants(@Param("schoolId") Long schoolId);
}
