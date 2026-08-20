package com.schoolsaavy.identity.repository;

import com.schoolsaavy.identity.domain.PersonalAccessToken;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;

/**
 * Sanctum's {@code personal_access_tokens}.
 *
 * <p>Lookups are by primary key: the token string carries its own row id
 * ({@code "{id}|{secret}"}), so verification never scans by hash.
 */
public interface PersonalAccessTokenRepository extends JpaRepository<PersonalAccessToken, Long> {

    List<PersonalAccessToken> findByTokenableTypeAndTokenableId(String tokenableType, Long tokenableId);

    /**
     * Records that a token was used.
     *
     * <p>Issued as a bulk update rather than a dirty-check on a managed entity so
     * that authenticating a request does not require an open write transaction on
     * the read path.
     */
    @Modifying
    @Query("update PersonalAccessToken t set t.lastUsedAt = :now where t.id = :id")
    int touchLastUsedAt(@Param("id") Long id, @Param("now") Instant now);
}
