package com.schoolsaavy.academics.repository;

import com.schoolsaavy.academics.domain.ClassRoom;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

/** {@code classes}. */
public interface ClassRoomRepository extends JpaRepository<ClassRoom, Long> {

    @EntityGraph(attributePaths = {"classTeacher", "classTeacher.user"})
    Page<ClassRoom> findBySchoolId(Long schoolId, Pageable pageable);

    @EntityGraph(attributePaths = {"classTeacher", "classTeacher.user"})
    List<ClassRoom> findBySchoolIdAndActiveTrueOrderByGradeLevelAscNameAsc(Long schoolId);

    Optional<ClassRoom> findByIdAndSchoolId(Long id, Long schoolId);

    /** Classes where this teacher is the form teacher — the "my classes" view. */
    @EntityGraph(attributePaths = {"classTeacher"})
    List<ClassRoom> findBySchoolIdAndClassTeacherIdOrderByGradeLevelAscNameAsc(
            Long schoolId, Long teacherId);

    /** Guards the {@code (school_id, name, section)} unique constraint. */
    @Query("""
           select count(c) > 0 from ClassRoom c
           where c.school.id = :schoolId and c.name = :name
             and ((:section is null and c.section is null) or c.section = :section)
             and (:excludeId is null or c.id <> :excludeId)
           """)
    boolean existsByNameAndSection(@Param("schoolId") Long schoolId,
                                   @Param("name") String name,
                                   @Param("section") String section,
                                   @Param("excludeId") Long excludeId);

    /** Active enrolment count, for capacity checks and class listings. */
    @Query("""
           select count(cs) from ClassStudent cs
           where cs.classRoom.id = :classId and cs.active = true
           """)
    long countActiveStudents(@Param("classId") Long classId);

    /**
     * A class by the name and section a person typed.
     *
     * <p>Used by the bulk importer, where the file names a class rather than giving
     * its id. Matched case-insensitively, and against a null section, since a
     * spreadsheet leaves the section blank for a class that has none.
     *
     * <p>Restricted to active classes: importing a student into an archived class
     * would place them somewhere nobody is looking.
     */
    @Query("""
           select c from ClassRoom c
           where c.school.id = :schoolId
             and c.active = true
             and lower(c.name) = lower(:name)
             and ((:section is null and c.section is null)
                  or lower(c.section) = lower(:section))
           order by c.id asc
           limit 1
           """)
    Optional<ClassRoom> findBySchoolIdAndNameAndSection(@Param("schoolId") Long schoolId,
                                                        @Param("name") String name,
                                                        @Param("section") String section);
}
