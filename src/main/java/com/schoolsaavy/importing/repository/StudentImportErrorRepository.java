package com.schoolsaavy.importing.repository;

import com.schoolsaavy.importing.domain.StudentImportError;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** {@code student_import_errors}. */
public interface StudentImportErrorRepository extends JpaRepository<StudentImportError, Long> {

    /** Ordered by row so the list reads like the spreadsheet. */
    Page<StudentImportError> findByStudentImportIdOrderByRowNumberAsc(Long importId, Pageable pageable);

    long countByStudentImportId(Long importId);

    @Modifying
    @Query("delete from StudentImportError e where e.studentImport.id = :importId")
    int deleteByStudentImportId(@Param("importId") Long importId);
}
