package com.schoolsaavy.importing.repository;

import com.schoolsaavy.importing.domain.StudentImport;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

/** {@code student_imports}. */
public interface StudentImportRepository extends JpaRepository<StudentImport, Long> {

    @EntityGraph(attributePaths = {"user"})
    Optional<StudentImport> findByIdAndSchoolId(Long id, Long schoolId);

    @EntityGraph(attributePaths = {"user"})
    @Query("""
           select i from StudentImport i
           where i.school.id = :schoolId
           order by i.createdAt desc, i.id desc
           """)
    Page<StudentImport> findForSchool(@Param("schoolId") Long schoolId, Pageable pageable);

    /**
     * Whether an import is already running for this school.
     *
     * <p>Two concurrent imports of overlapping files would race on the
     * admission-number unique key, and the loser's rows would fail for a reason
     * that has nothing to do with the data.
     */
    @Query("""
           select count(i) > 0 from StudentImport i
           where i.school.id = :schoolId
             and i.status in (com.schoolsaavy.importing.domain.ImportStatus.PENDING,
                              com.schoolsaavy.importing.domain.ImportStatus.PROCESSING)
           """)
    boolean hasRunInProgress(@Param("schoolId") Long schoolId);
}
