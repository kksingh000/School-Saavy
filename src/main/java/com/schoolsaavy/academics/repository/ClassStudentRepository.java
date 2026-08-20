package com.schoolsaavy.academics.repository;

import com.schoolsaavy.academics.domain.ClassStudent;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/** {@code class_student} — enrolments. */
public interface ClassStudentRepository extends JpaRepository<ClassStudent, Long> {

    /**
     * Current class name for many students at once.
     *
     * <p>The batch form of {@link #findCurrentEnrollment}. Consolidated fee views
     * render a class name per student; asking row by row would be one query per
     * student on a page of dues.
     *
     * <p>Ordered id-descending within each student so the caller keeps the first
     * row it sees, matching the single-student query's tie-break.
     */
    @Query("""
           select cs.student.id as studentId, cs.classRoom.name as className
           from ClassStudent cs
           where cs.student.id in :studentIds and cs.active = true
           order by cs.student.id asc, cs.id desc
           """)
    List<StudentClassName> findCurrentClassNames(@Param("studentIds") Collection<Long> studentIds);

    /** Projection for {@link #findCurrentClassNames}. */
    interface StudentClassName {
        Long getStudentId();

        String getClassName();
    }

    @EntityGraph(attributePaths = {"student"})
    List<ClassStudent> findByClassRoomIdAndActiveTrueOrderByRollNumberAsc(Long classId);

    @EntityGraph(attributePaths = {"classRoom"})
    List<ClassStudent> findByStudentIdAndActiveTrueOrderByIdDesc(Long studentId);

    Optional<ClassStudent> findByClassRoomIdAndStudentId(Long classId, Long studentId);

    boolean existsByClassRoomIdAndStudentId(Long classId, Long studentId);

    /**
     * The student's current class — the most recent active enrolment.
     *
     * <p>{@code StudentResource} reads roll number and class name off this row.
     * Ordered by id descending because a student can hold several active
     * enrolments (nothing in the schema prevents it) and the source's
     * {@code currentClass->first()} takes whichever the database returns first.
     */
    @Query("""
           select cs from ClassStudent cs
           where cs.student.id = :studentId and cs.active = true
           order by cs.id desc
           limit 1
           """)
    Optional<ClassStudent> findCurrentEnrollment(@Param("studentId") Long studentId);

    /** Highest roll number currently issued in a class, for the next-number helper. */
    @Query("""
           select coalesce(max(cs.rollNumber), 0) from ClassStudent cs
           where cs.classRoom.id = :classId
           """)
    int maxRollNumber(@Param("classId") Long classId);

    /**
     * Roll numbers already taken in a class.
     *
     * <p>Includes <em>inactive</em> enrolments: the unique constraint is
     * {@code (class_id, roll_number)} with no active predicate, so a number
     * belonging to a departed student still cannot be reused.
     */
    @Query("select cs.rollNumber from ClassStudent cs where cs.classRoom.id = :classId")
    List<Integer> findUsedRollNumbers(@Param("classId") Long classId);

    boolean existsByClassRoomIdAndRollNumber(Long classId, int rollNumber);

    /**
     * Class ids the given students are actively enrolled in.
     *
     * <p>Ids only, and distinct: callers use this for access decisions, where
     * loading whole enrolment rows to read one column each would be waste.
     */
    @Query("""
           select distinct cs.classRoom.id from ClassStudent cs
           where cs.student.id in :studentIds and cs.active = true
           """)
    List<Long> findActiveClassIdsForStudents(@Param("studentIds") Collection<Long> studentIds);

    /**
     * Every actively enrolled student in a school.
     *
     * <p>Backs a whole-school promotion run. Soft-deleted students are excluded —
     * a withdrawn student should not be evaluated for promotion.
     *
     * <p>Ordered by class then student so a batch processes a school in a
     * predictable order, which makes a partially-completed run easier to reason
     * about.
     */
    @Query("""
           select distinct cs.student.id from ClassStudent cs
           where cs.classRoom.school.id = :schoolId
             and cs.active = true
             and cs.student.deletedAt is null
           order by cs.student.id asc
           """)
    List<Long> findActiveStudentIdsForSchool(@Param("schoolId") Long schoolId);

    /** The same, narrowed to particular classes. */
    @Query("""
           select distinct cs.student.id from ClassStudent cs
           where cs.classRoom.school.id = :schoolId
             and cs.classRoom.id in :classIds
             and cs.active = true
             and cs.student.deletedAt is null
           order by cs.student.id asc
           """)
    List<Long> findActiveStudentIdsInClasses(@Param("schoolId") Long schoolId,
                                             @Param("classIds") Collection<Long> classIds);

    /**
     * Students actively enrolled in more than one class at once.
     *
     * <p>Nothing in the schema prevents this — the unique key is
     * {@code (class_id, student_id)}, which stops duplicates within a class but not
     * across them. It makes "the student's class" ambiguous, which is precisely
     * what promotion and camera access both depend on.
     */
    @Query("""
           select cs.student.id as studentId, count(cs) as enrolmentCount
           from ClassStudent cs
           where cs.classRoom.school.id = :schoolId
             and cs.active = true
             and cs.student.deletedAt is null
           group by cs.student.id
           having count(cs) > 1
           order by cs.student.id asc
           """)
    List<DuplicateEnrolment> findStudentsWithMultipleActiveEnrolments(
            @Param("schoolId") Long schoolId);

    /** Projection for {@link #findStudentsWithMultipleActiveEnrolments}. */
    interface DuplicateEnrolment {
        Long getStudentId();

        Long getEnrolmentCount();
    }
}
