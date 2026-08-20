package com.schoolsaavy.fees.repository;

import com.schoolsaavy.fees.domain.FeeStructure;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

/** {@code fee_structures}. */
public interface FeeStructureRepository extends JpaRepository<FeeStructure, Long> {

    @EntityGraph(attributePaths = {"classRoom", "academicYear"})
    Page<FeeStructure> findBySchoolId(Long schoolId, Pageable pageable);

    @EntityGraph(attributePaths = {"classRoom", "academicYear"})
    Page<FeeStructure> findBySchoolIdAndClassRoomId(Long schoolId, Long classId, Pageable pageable);

    @EntityGraph(attributePaths = {"classRoom", "academicYear"})
    Page<FeeStructure> findBySchoolIdAndAcademicYearId(Long schoolId, Long yearId, Pageable pageable);

    Optional<FeeStructure> findByIdAndSchoolId(Long id, Long schoolId);

    /** Blocks deletion while students are enrolled on the structure. */
    @Query("select count(p) > 0 from StudentFeePlan p where p.feeStructure.id = :structureId")
    boolean hasStudentPlans(@Param("structureId") Long structureId);
}
