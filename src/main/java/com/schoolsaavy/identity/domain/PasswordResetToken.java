package com.schoolsaavy.identity.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

/**
 * {@code password_reset_tokens} — holds one in-flight reset per email address.
 *
 * <p>Laravel's stock table, reused by {@code PasswordResetService}. Structural
 * details that differ from every other table here, and are preserved:
 * <ul>
 *   <li>the primary key is {@code email}, not a surrogate {@code id};</li>
 *   <li>there is no {@code updated_at} — only {@code created_at};</li>
 *   <li>{@link #token} stores a <strong>bcrypt hash of a 6-digit OTP</strong>,
 *       not a random URL token. The flow is OTP-based, not link-based.</li>
 * </ul>
 *
 * <p>Because {@code email} is the PK, requesting a new OTP replaces any previous
 * one — the service deletes before inserting.
 *
 * <p>A second, near-identical table {@code password_resets} exists from migration
 * {@code 2024_01_01_000007} and is never used; it is not mapped.
 */
@Entity
@Table(name = "password_reset_tokens")
public class PasswordResetToken {

    /** OTP lifetime, hard-coded as 15 minutes in {@code PasswordResetService}. */
    public static final int EXPIRY_MINUTES = 15;

    @Id
    @Column(name = "email", nullable = false)
    private String email;

    /** bcrypt hash of the 6-digit OTP. */
    @Column(name = "token", nullable = false)
    private String token;

    @Column(name = "created_at")
    private Instant createdAt;

    protected PasswordResetToken() {
        // JPA
    }

    public PasswordResetToken(String email, String hashedOtp, Instant createdAt) {
        this.email = email;
        this.token = hashedOtp;
        this.createdAt = createdAt;
    }

    /**
     * Mirrors {@code Carbon::parse($createdAt)->addMinutes(15)->isPast()}.
     *
     * <p>A null {@code created_at} is treated as expired — the column is nullable
     * in the schema, and a token whose age cannot be established must not be
     * accepted.
     */
    public boolean isExpired(Instant now) {
        if (createdAt == null) {
            return true;
        }
        return now.isAfter(createdAt.plusSeconds(EXPIRY_MINUTES * 60L));
    }

    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }

    public String getToken() { return token; }
    public void setToken(String token) { this.token = token; }

    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
}
