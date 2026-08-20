package com.schoolsaavy.platform.repository;

import com.schoolsaavy.platform.domain.Module;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

/** {@code modules} — the global feature catalogue. Not tenant-scoped. */
public interface ModuleRepository extends JpaRepository<Module, Long> {

    Optional<Module> findBySlug(String slug);

    /** The catalogue as the pricing and listing endpoints present it. */
    List<Module> findByActiveTrueOrderBySortOrderAscNameAsc();

    List<Module> findAllByOrderBySortOrderAscNameAsc();
}
