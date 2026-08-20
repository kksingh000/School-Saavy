package com.schoolsaavy.identity.repository;

import com.schoolsaavy.identity.domain.SuperAdmin;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

/**
 * {@code super_admins}.
 *
 * <p>{@link #existsByUserId} backs the second half of the {@code CheckSuperAdmin}
 * guard, which requires both the {@code super_admin} role and an existing profile
 * row before allowing access.
 */
public interface SuperAdminRepository extends JpaRepository<SuperAdmin, Long> {

    Optional<SuperAdmin> findByUserId(Long userId);

    boolean existsByUserId(Long userId);
}
