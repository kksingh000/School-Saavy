package com.schoolsaavy.assignment.repository;

import com.schoolsaavy.assignment.domain.Assignment;
import com.schoolsaavy.assignment.domain.AssignmentType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/** {@code assignments}. */
public interface AssignmentRepository
        extends JpaRepository<Assignment, Long>, JpaSpecificationExecutor<Assignment> {

    @EntityGraph(attributePaths = {"subject", "teacher", "teacher.user", "classRoom"})
    Page<Assignment> findBySchoolId(Long schoolId, Pageable pageable);

    Optional<Assignment> findByIdAndSchoolId(Long id, Long schoolId);

    @EntityGraph(attributePaths = {"subject", "teacher", "classRoom"})
    Page<Assignment> findBySchoolIdAndClassRoomId(Long schoolId, Long classId, Pageable pageable);

    @EntityGraph(attributePaths = {"subject", "classRoom"})
    Page<Assignment> findBySchoolIdAndTeacherId(Long schoolId, Long teacherId, Pageable pageable);

    Page<Assignment> findBySchoolIdAndType(Long schoolId, AssignmentType type, Pageable pageable);

    /** Upcoming work for a class — drafts excluded, since students cannot see them. */
    @Query("""
           select a from Assignment a
           where a.school.id = :schoolId and a.classRoom.id = :classId
             and a.active = true
             and a.status <> com.schoolsaavy.assignment.domain.AssignmentStatus.DRAFT
             and a.dueDate between :from and :to
           order by a.dueDate asc
           """)
    List<Assignment> findUpcomingForClass(@Param("schoolId") Long schoolId,
                                          @Param("classId") Long classId,
                                          @Param("from") LocalDate from,
                                          @Param("to") LocalDate to);

    /**
     * Assignments visible to one student — those set for any class they are
     * actively enrolled in.
     *
     * <p>Native SQL: the path runs assignment -> class -> class_student -> student,
     * and expressing it as an entity join would pull the enrolment graph into
     * memory for what is a simple existence test.
     */
    @Query(value = """
                   SELECT a.* FROM assignments a
                   JOIN class_student cs ON cs.class_id = a.class_id AND cs.is_active = 1
                   WHERE cs.student_id = :studentId
                     AND a.school_id = :schoolId
                     AND a.is_active = 1
                     AND a.status <> 'draft'
                   ORDER BY a.due_date DESC
                   """, nativeQuery = true)
    List<Assignment> findForStudent(@Param("schoolId") Long schoolId,
                                    @Param("studentId") Long studentId);

    /** Counts by status, for the teacher dashboard. */
    @Query("""
           select a.status as status, count(a) as total from Assignment a
           where a.school.id = :schoolId and a.teacher.id = :teacherId
           group by a.status
           """)
    List<StatusCount> countByStatusForTeacher(@Param("schoolId") Long schoolId,
                                              @Param("teacherId") Long teacherId);

    interface StatusCount {
        com.schoolsaavy.assignment.domain.AssignmentStatus getStatus();

        long getTotal();
    }
}
