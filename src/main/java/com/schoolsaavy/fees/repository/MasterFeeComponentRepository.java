package com.schoolsaavy.fees.repository;

import com.schoolsaavy.fees.domain.MasterFeeComponent;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

/** {@code master_fee_components} — global catalogue, not tenant-scoped. */
public interface MasterFeeComponentRepository extends JpaRepository<MasterFeeComponent, Long> {

    List<MasterFeeComponent> findByActiveTrueOrderByCategoryAscNameAsc();

    List<MasterFeeComponent> findByActiveTrueAndCategoryOrderByNameAsc(String category);

    List<MasterFeeComponent> findByActiveTrueAndRequiredOrderByNameAsc(boolean required);

    Optional<MasterFeeComponent> findByName(String name);
}
