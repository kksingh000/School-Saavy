package com.schoolsaavy.monitoring.repository;

import com.schoolsaavy.monitoring.domain.CameraSchedule;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

/** {@code camera_schedules}. */
public interface CameraScheduleRepository extends JpaRepository<CameraSchedule, Long> {

    List<CameraSchedule> findByCameraIdOrderByDayOfWeekAscStartTimeAsc(Long cameraId);

    /**
     * Active windows for a camera on one weekday.
     *
     * <p>The day is matched on the stored lowercase name rather than an ordinal,
     * so the query does not depend on the ENUM's declaration order.
     */
    @Query("""
           select s from CameraSchedule s
           where s.camera.id = :cameraId
             and s.active = true
             and lower(s.dayOfWeek) = lower(:day)
           order by s.startTime asc
           """)
    List<CameraSchedule> findActiveForDay(@Param("cameraId") Long cameraId,
                                          @Param("day") String day);
}
