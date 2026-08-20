package com.schoolsaavy.identity.repository;

import com.schoolsaavy.identity.domain.PasswordResetToken;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;

/**
 * {@code password_reset_tokens}. The primary key is the email address, so there
 * is at most one in-flight OTP per account.
 */
public interface PasswordResetTokenRepository extends JpaRepository<PasswordResetToken, String> {

    @Modifying
    @Query("delete from PasswordResetToken t where t.email = :email")
    int deleteByEmail(@Param("email") String email);

    /** Backs cleanup of tokens past their 15-minute lifetime. */
    @Modifying
    @Query("delete from PasswordResetToken t where t.createdAt < :cutoff")
    int deleteExpired(@Param("cutoff") Instant cutoff);
}
