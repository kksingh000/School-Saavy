package com.schoolsaavy.monitoring.repository;

import com.schoolsaavy.monitoring.domain.CameraStatus;
import com.schoolsaavy.monitoring.domain.CameraType;
import com.schoolsaavy.monitoring.domain.SchoolCamera;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/** {@code school_cameras}. */
public interface SchoolCameraRepository extends JpaRepository<SchoolCamera, Long> {

    @EntityGraph(attributePaths = {"room"})
    @Query("""
           select c from SchoolCamera c
           where c.id = :id and c.school.id = :schoolId and c.deletedAt is null
           """)
    Optional<SchoolCamera> findByIdAndSchoolId(@Param("id") Long id, @Param("schoolId") Long schoolId);

    @EntityGraph(attributePaths = {"room"})
    @Query("""
           select c from SchoolCamera c
           where c.school.id = :schoolId
             and c.deletedAt is null
             and (:status is null or c.status = :status)
             and (:type is null or c.cameraType = :type)
             and (:roomId is null or c.room.id = :roomId)
           order by c.cameraName asc, c.id asc
           """)
    Page<SchoolCamera> search(@Param("schoolId") Long schoolId,
                              @Param("status") CameraStatus status,
                              @Param("type") CameraType type,
                              @Param("roomId") Long roomId,
                              Pageable pageable);

    /**
     * Cameras a parent may see, by their children's classes.
     *
     * <p>Mirrors the source's listing filter exactly: active cameras whose privacy
     * level permits parent viewing, assigned to one of the given rooms. Note it
     * excludes unassigned cameras, which the access check nonetheless allows —
     * see A40 in {@code CameraAccessRules}.
     */
    @EntityGraph(attributePaths = {"room"})
    @Query("""
           select c from SchoolCamera c
           where c.school.id = :schoolId
             and c.deletedAt is null
             and c.status = com.schoolsaavy.monitoring.domain.CameraStatus.ACTIVE
             and c.privacyLevel in (com.schoolsaavy.monitoring.domain.PrivacyLevel.PUBLIC,
                                    com.schoolsaavy.monitoring.domain.PrivacyLevel.RESTRICTED)
             and c.room.id in :roomIds
           order by c.cameraName asc, c.id asc
           """)
    List<SchoolCamera> findViewableInRooms(@Param("schoolId") Long schoolId,
                                           @Param("roomIds") Collection<Long> roomIds);

    @Query("""
           select c.status as key, count(c) as total from SchoolCamera c
           where c.school.id = :schoolId and c.deletedAt is null
           group by c.status
           """)
    List<StatusCount> countByStatus(@Param("schoolId") Long schoolId);

    interface StatusCount {
        CameraStatus getKey();

        Long getTotal();
    }
}
