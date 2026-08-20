package com.schoolsaavy.academics.repository;

import com.schoolsaavy.academics.domain.ClassSchedule;
import com.schoolsaavy.academics.domain.Weekday;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalTime;
import java.util.List;
import java.util.Optional;

/** {@code class_schedules} — the weekly timetable. */
public interface ClassScheduleRepository extends JpaRepository<ClassSchedule, Long> {

    @EntityGraph(attributePaths = {"subject", "teacher", "teacher.user", "classRoom"})
    List<ClassSchedule> findBySchoolIdAndClassRoomIdAndActiveTrueOrderByDayOfWeekAscStartTimeAsc(
            Long schoolId, Long classId);

    @EntityGraph(attributePaths = {"subject", "teacher", "classRoom"})
    List<ClassSchedule> findBySchoolIdAndTeacherIdAndActiveTrueOrderByDayOfWeekAscStartTimeAsc(
            Long schoolId, Long teacherId);

    @EntityGraph(attributePaths = {"subject", "teacher", "teacher.user", "classRoom"})
    List<ClassSchedule> findBySchoolIdAndActiveTrueOrderByDayOfWeekAscStartTimeAsc(Long schoolId);

    Optional<ClassSchedule> findByIdAndSchoolId(Long id, Long schoolId);

    /**
     * Active periods that clash with a proposed slot for a <b>teacher</b>.
     *
     * <p>The source spells the overlap out as three OR'd predicates (new start
     * inside existing, new end inside existing, new encompassing existing). Their
     * union is exactly the standard half-open interval test
     * {@code existing.start < new.end AND existing.end > new.start}, which is what
     * is used here — same results, one predicate, and index-friendly.
     *
     * <p>Half-open, so adjacent periods (one ending as the next begins) do not clash.
     */
    @Query("""
           select s from ClassSchedule s
           where s.teacher.id = :teacherId
             and s.dayOfWeek = :dayOfWeek
             and s.active = true
             and s.startTime < :endTime
             and s.endTime > :startTime
             and (:excludeId is null or s.id <> :excludeId)
           """)
    List<ClassSchedule> findTeacherConflicts(@Param("teacherId") Long teacherId,
                                             @Param("dayOfWeek") Weekday dayOfWeek,
                                             @Param("startTime") LocalTime startTime,
                                             @Param("endTime") LocalTime endTime,
                                             @Param("excludeId") Long excludeId);

    /** The same overlap test, applied to a class's own timetable. */
    @Query("""
           select s from ClassSchedule s
           where s.classRoom.id = :classId
             and s.dayOfWeek = :dayOfWeek
             and s.active = true
             and s.startTime < :endTime
             and s.endTime > :startTime
             and (:excludeId is null or s.id <> :excludeId)
           """)
    List<ClassSchedule> findClassConflicts(@Param("classId") Long classId,
                                           @Param("dayOfWeek") Weekday dayOfWeek,
                                           @Param("startTime") LocalTime startTime,
                                           @Param("endTime") LocalTime endTime,
                                           @Param("excludeId") Long excludeId);

    /** Backs {@code replaceTimetable}, which clears a class's slots first. */
    @Modifying
    @Query("delete from ClassSchedule s where s.classRoom.id = :classId")
    int deleteByClassRoomId(@Param("classId") Long classId);

    /** Distinct room numbers in use, for the filter-options endpoint. */
    @Query("""
           select distinct s.roomNumber from ClassSchedule s
           where s.school.id = :schoolId and s.roomNumber is not null
           order by s.roomNumber asc
           """)
    List<String> findDistinctRoomNumbers(@Param("schoolId") Long schoolId);
}
