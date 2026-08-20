package com.schoolsaavy.identity.domain;

import com.schoolsaavy.common.persistence.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.time.Instant;

/**
 * {@code personal_access_tokens} — Laravel Sanctum's token store, reused verbatim
 * so tokens already held by deployed clients keep working (D-001).
 *
 * <h2>Token format</h2>
 * The string handed to a client is {@code "{id}|{plaintextSecret}"}. Only
 * {@code SHA-256(plaintextSecret)}, hex-encoded, is stored in {@link #token} —
 * the plaintext is never persisted. Verification splits on the first {@code |},
 * looks the row up by id, and compares hashes in constant time.
 *
 * <h2>Expiry</h2>
 * {@link #expiresAt} exists in the schema but Sanctum <strong>never populates
 * it</strong>; expiry is computed as {@code createdAt + config expiration}. A
 * consequence is that changing the configured lifetime retroactively expires — or
 * revives — already-issued tokens. Preserved deliberately (A14 / D-003), because
 * {@code GET /api/auth/check} reports the derived value to clients.
 *
 * <h2>Polymorphic owner</h2>
 * {@code tokenable_type} / {@code tokenable_id} are Laravel's morph columns. Only
 * {@code App\Models\User} is ever stored, so the association is modelled as a
 * plain id plus a constant discriminator rather than as a JPA inheritance
 * hierarchy — and the discriminator must keep the PHP class name so tokens remain
 * readable by the Laravel app during a phased cutover.
 */
@Entity
@Table(name = "personal_access_tokens")
public class PersonalAccessToken extends BaseEntity {

    /** The only {@code tokenable_type} the application writes. */
    public static final String TOKENABLE_TYPE_USER = "App\\Models\\User";

    @Column(name = "tokenable_type", nullable = false)
    private String tokenableType = TOKENABLE_TYPE_USER;

    @Column(name = "tokenable_id", nullable = false)
    private Long tokenableId;

    @Column(name = "name", nullable = false)
    private String name;

    /** Hex-encoded SHA-256 of the plaintext secret. 64 characters. */
    @Column(name = "token", nullable = false, length = 64, unique = true)
    private String token;

    /** Sanctum's ability list. The source always issues {@code ["*"]}. */
    @Column(name = "abilities", columnDefinition = "text")
    private String abilities;

    @Column(name = "last_used_at")
    private Instant lastUsedAt;

    /** Present in the schema, never written by Sanctum. See class javadoc. */
    @Column(name = "expires_at")
    private Instant expiresAt;

    protected PersonalAccessToken() {
        // JPA
    }

    public PersonalAccessToken(Long userId, String name, String hashedToken, String abilities) {
        this.tokenableType = TOKENABLE_TYPE_USER;
        this.tokenableId = userId;
        this.name = name;
        this.token = hashedToken;
        this.abilities = abilities;
    }

    /**
     * Whether this token has expired, computed the way Sanctum does.
     *
     * @param expirationMinutes configured lifetime; the token never expires when
     *                          this is {@code null} or non-positive
     */
    public boolean isExpired(Integer expirationMinutes, Instant now) {
        if (expirationMinutes == null || expirationMinutes <= 0) {
            return false;
        }
        Instant createdAt = getCreatedAt();
        if (createdAt == null) {
            // A row with no created_at cannot be aged; Sanctum would treat the
            // null as epoch and expire it. Fail closed.
            return true;
        }
        return now.isAfter(expiresAt(expirationMinutes));
    }

    /** The derived expiry instant, matching {@code AuthController::checkToken}. */
    public Instant expiresAt(int expirationMinutes) {
        Instant createdAt = getCreatedAt();
        return createdAt == null ? Instant.EPOCH : createdAt.plusSeconds(expirationMinutes * 60L);
    }

    public String getTokenableType() { return tokenableType; }
    public void setTokenableType(String tokenableType) { this.tokenableType = tokenableType; }

    public Long getTokenableId() { return tokenableId; }
    public void setTokenableId(Long tokenableId) { this.tokenableId = tokenableId; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public String getToken() { return token; }
    public void setToken(String token) { this.token = token; }

    public String getAbilities() { return abilities; }
    public void setAbilities(String abilities) { this.abilities = abilities; }

    public Instant getLastUsedAt() { return lastUsedAt; }
    public void setLastUsedAt(Instant lastUsedAt) { this.lastUsedAt = lastUsedAt; }

    public Instant getExpiresAt() { return expiresAt; }
    public void setExpiresAt(Instant expiresAt) { this.expiresAt = expiresAt; }
}
