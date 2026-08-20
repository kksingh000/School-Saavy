package com.schoolsaavy.identity.repository;

import com.schoolsaavy.identity.domain.School;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

/** {@code schools} — the tenant root. */
public interface SchoolRepository extends JpaRepository<School, Long> {

    Optional<School> findByCode(String code);

    Optional<School> findByEmail(String email);

    /**
     * Cross-tenant school search — super-admin only.
     *
     * <p>The one query in the application that deliberately spans schools. Reachable
     * only behind {@code hasRole('SUPER_ADMIN')}; nothing tenant-scoped calls it.
     *
     * <p>Soft-deleted schools are excluded: a deleted school should not reappear in
     * the platform list, and un-deleting is a database operation, not an API one.
     */
    @org.springframework.data.jpa.repository.Query("""
           select s from School s
           where s.deletedAt is null
             and (:search is null
                  or lower(s.name) like :search
                  or lower(s.code) like :search
                  or lower(s.email) like :search)
             and (:active is null or s.active = :active)
           order by s.name asc, s.id asc
           """)
    org.springframework.data.domain.Page<School> searchForSuperAdmin(
            @org.springframework.data.repository.query.Param("search") String search,
            @org.springframework.data.repository.query.Param("active") Boolean active,
            org.springframework.data.domain.Pageable pageable);
}
