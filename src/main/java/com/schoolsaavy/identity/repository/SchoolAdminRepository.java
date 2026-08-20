package com.schoolsaavy.identity.repository;

import com.schoolsaavy.identity.domain.SchoolAdmin;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

/** {@code school_admins} — profile binding a user to exactly one school. */
public interface SchoolAdminRepository extends JpaRepository<SchoolAdmin, Long> {

    @EntityGraph(attributePaths = {"school"})
    Optional<SchoolAdmin> findByUserId(Long userId);
}
