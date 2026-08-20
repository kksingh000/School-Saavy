package com.schoolsaavy.attendance.repository;

import com.schoolsaavy.attendance.domain.Attendance;
import com.schoolsaavy.attendance.domain.AttendanceStatus;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/** {@code attendances}. */
public interface AttendanceRepository extends JpaRepository<Attendance, Long> {

    /**
     * The unique key is {@code (student_id, date)} — no class, no school — so this
     * is the lookup that decides insert-versus-update.
     */
    Optional<Attendance> findByStudentIdAndDate(Long studentId, LocalDate date);

    @EntityGraph(attributePaths = {"student"})
    List<Attendance> findBySchoolIdAndClassRoomIdAndDateOrderByStudentIdAsc(
            Long schoolId, Long classId, LocalDate date);

    @EntityGraph(attributePaths = {"student"})
    List<Attendance> findBySchoolIdAndClassRoomIdAndDateBetweenOrderByDateAsc(
            Long schoolId, Long classId, LocalDate from, LocalDate to);

    List<Attendance> findBySchoolIdAndStudentIdAndDateBetweenOrderByDateAsc(
            Long schoolId, Long studentId, LocalDate from, LocalDate to);

    /** Bulk fetch for the upsert path, so marking a class is not N queries. */
    @Query("""
           select a from Attendance a
           where a.school.id = :schoolId and a.date = :date and a.student.id in :studentIds
           """)
    List<Attendance> findForStudentsOnDate(@Param("schoolId") Long schoolId,
                                           @Param("date") LocalDate date,
                                           @Param("studentIds") List<Long> studentIds);

    /** Status tallies for a class on one day. */
    @Query("""
           select a.status as status, count(a) as total from Attendance a
           where a.school.id = :schoolId and a.classRoom.id = :classId and a.date = :date
           group by a.status
           """)
    List<StatusCount> countByStatusForClassOnDate(@Param("schoolId") Long schoolId,
                                                  @Param("classId") Long classId,
                                                  @Param("date") LocalDate date);

    /** Status tallies for one student over a window — backs the percentage. */
    @Query("""
           select a.status as status, count(a) as total from Attendance a
           where a.school.id = :schoolId and a.student.id = :studentId
             and a.date between :from and :to
           group by a.status
           """)
    List<StatusCount> countByStatusForStudent(@Param("schoolId") Long schoolId,
                                              @Param("studentId") Long studentId,
                                              @Param("from") LocalDate from,
                                              @Param("to") LocalDate to);

    /**
     * Students whose attendance over a window falls below a threshold.
     *
     * <p>Native SQL: the percentage is computed in the database so the weekly
     * scheduled check does not pull every attendance row into memory. Only
     * {@code present} and {@code late} count as attended, matching
     * {@link AttendanceStatus#countsAsPresent()}.
     */
    @Query(value = """
                   SELECT a.student_id AS studentId,
                          COUNT(*)     AS totalDays,
                          SUM(CASE WHEN a.status IN ('present','late') THEN 1 ELSE 0 END) AS presentDays
                   FROM attendances a
                   WHERE a.school_id = :schoolId
                     AND a.date BETWEEN :from AND :to
                   GROUP BY a.student_id
                   HAVING COUNT(*) > 0
                      AND (SUM(CASE WHEN a.status IN ('present','late') THEN 1 ELSE 0 END) * 100.0
                           / COUNT(*)) < :threshold
                   """, nativeQuery = true)
    List<LowAttendanceRow> findLowAttendance(@Param("schoolId") Long schoolId,
                                             @Param("from") LocalDate from,
                                             @Param("to") LocalDate to,
                                             @Param("threshold") double threshold);

    /** Consecutive-absence detection needs the raw sequence, newest first. */
    @Query("""
           select a from Attendance a
           where a.school.id = :schoolId and a.student.id = :studentId and a.date <= :asOf
           order by a.date desc
           """)
    List<Attendance> findRecentForStudent(@Param("schoolId") Long schoolId,
                                          @Param("studentId") Long studentId,
                                          @Param("asOf") LocalDate asOf);

    /** Projection for the group-by queries. */
    interface StatusCount {
        AttendanceStatus getStatus();

        long getTotal();
    }

    /** Projection for {@link #findLowAttendance}. */
    interface LowAttendanceRow {
        Long getStudentId();

        long getTotalDays();

        long getPresentDays();
    }
}
