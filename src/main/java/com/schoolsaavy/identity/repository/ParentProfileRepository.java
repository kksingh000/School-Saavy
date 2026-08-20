package com.schoolsaavy.identity.repository;

import com.schoolsaavy.identity.domain.ParentProfile;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

/** {@code parents}. */
public interface ParentProfileRepository extends JpaRepository<ParentProfile, Long> {

    Optional<ParentProfile> findByUserId(Long userId);
}
