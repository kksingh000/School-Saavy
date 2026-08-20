package com.schoolsaavy.fees.repository;

import com.schoolsaavy.fees.domain.StudentFeePlanComponent;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

/** {@code student_fee_plan_components}. */
public interface StudentFeePlanComponentRepository
        extends JpaRepository<StudentFeePlanComponent, Long> {

    @EntityGraph(attributePaths = {"component", "component.masterComponent"})
    List<StudentFeePlanComponent> findByStudentFeePlanId(Long planId);

    /** Only active components generate installments. */
    @EntityGraph(attributePaths = {"component"})
    List<StudentFeePlanComponent> findByStudentFeePlanIdAndActiveTrue(Long planId);

    @Modifying
    @Query("delete from StudentFeePlanComponent c where c.studentFeePlan.id = :planId")
    int deleteByStudentFeePlanId(@Param("planId") Long planId);
}
