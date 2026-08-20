package com.schoolsaavy.fees.repository;

import com.schoolsaavy.fees.domain.StudentFeePlan;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

/** {@code student_fee_plans}. */
public interface StudentFeePlanRepository extends JpaRepository<StudentFeePlan, Long> {

    @EntityGraph(attributePaths = {"student", "feeStructure", "feeStructure.academicYear"})
    Page<StudentFeePlan> findBySchoolId(Long schoolId, Pageable pageable);

    @EntityGraph(attributePaths = {"student", "feeStructure"})
    Page<StudentFeePlan> findBySchoolIdAndStudentId(Long schoolId, Long studentId, Pageable pageable);

    Optional<StudentFeePlan> findByIdAndSchoolId(Long id, Long schoolId);

    /** Guards the {@code (school_id, student_id, fee_structure_id)} unique constraint. */
    boolean existsBySchoolIdAndStudentIdAndFeeStructureId(Long schoolId, Long studentId, Long structureId);

    @EntityGraph(attributePaths = {"feeStructure", "feeStructure.academicYear"})
    List<StudentFeePlan> findByStudentIdAndActiveTrueOrderByIdDesc(Long studentId);

    /** Every student enrolled on a structure — the bulk plan-creation path. */
    List<StudentFeePlan> findByFeeStructureId(Long feeStructureId);
}
