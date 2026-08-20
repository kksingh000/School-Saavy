package com.schoolsaavy.fees.repository;

import com.schoolsaavy.fees.domain.FeeStructureComponent;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

/** {@code fee_structure_components}. */
public interface FeeStructureComponentRepository extends JpaRepository<FeeStructureComponent, Long> {

    @EntityGraph(attributePaths = {"masterComponent"})
    List<FeeStructureComponent> findByFeeStructureId(Long feeStructureId);

    List<FeeStructureComponent> findByFeeStructureIdAndRequiredTrue(Long feeStructureId);

    @Modifying
    @Query("delete from FeeStructureComponent c where c.feeStructure.id = :structureId")
    int deleteByFeeStructureId(@Param("structureId") Long structureId);
}
