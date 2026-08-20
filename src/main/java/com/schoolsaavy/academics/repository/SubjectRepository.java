package com.schoolsaavy.academics.repository;

import com.schoolsaavy.academics.domain.Subject;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

/** {@code subjects}. */
public interface SubjectRepository extends JpaRepository<Subject, Long> {

    Page<Subject> findBySchoolId(Long schoolId, Pageable pageable);

    List<Subject> findBySchoolIdAndActiveTrueOrderByNameAsc(Long schoolId);

    Optional<Subject> findByIdAndSchoolId(Long id, Long schoolId);

    /**
     * {@code code} is globally unique in this schema, not per-school, so the
     * check deliberately spans tenants.
     */
    @Query("""
           select count(s) > 0 from Subject s
           where s.code = :code and (:excludeId is null or s.id <> :excludeId)
           """)
    boolean existsByCode(@Param("code") String code, @Param("excludeId") Long excludeId);

    /** Subjects assigned to a class, via {@code class_subject}. */
    @Query("""
           select cs.subject from ClassSubject cs
           where cs.classRoom.id = :classId
           order by cs.subject.name asc
           """)
    List<Subject> findByClassId(@Param("classId") Long classId);

    /**
     * Subjects a teacher is timetabled to teach.
     *
     * <p>Derived from {@code class_schedules} rather than a direct link — there is
     * no teacher-subject association table, so "their subjects" means "subjects
     * they have periods for".
     */
    @Query(value = """
                   SELECT DISTINCT s.* FROM subjects s
                   JOIN class_schedules cs ON cs.subject_id = s.id
                   WHERE cs.teacher_id = :teacherId
                     AND cs.is_active = 1
                     AND s.deleted_at IS NULL
                   ORDER BY s.name ASC
                   """, nativeQuery = true)
    List<Subject> findByTeacherId(@Param("teacherId") Long teacherId);
}
