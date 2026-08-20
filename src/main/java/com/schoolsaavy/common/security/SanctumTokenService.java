package com.schoolsaavy.common.security;

import com.schoolsaavy.common.config.AuthProperties;
import com.schoolsaavy.identity.domain.PersonalAccessToken;
import com.schoolsaavy.identity.repository.PersonalAccessTokenRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Optional;

/**
 * Issues and verifies tokens using <strong>Laravel Sanctum's exact scheme</strong>,
 * against the same {@code personal_access_tokens} table.
 *
 * <h2>Why not JWT</h2>
 * Reproducing Sanctum keeps every token already held by a deployed mobile or web
 * client valid, and retains server-side revocation. Switching to JWT would force
 * a fleet-wide re-login for no functional gain (D-001).
 *
 * <h2>The scheme</h2>
 * <ol>
 *   <li>Generate 40 random characters — Sanctum uses {@code Str::random(40)}.</li>
 *   <li>Store {@code SHA-256(plaintext)} hex-encoded in {@code token}.</li>
 *   <li>Hand the client {@code "{row id}|{plaintext}"}.</li>
 * </ol>
 * Verification splits on the <em>first</em> {@code |}, loads the row by id, and
 * compares hashes with a constant-time equality check — mirroring
 * {@code hash_equals($token->token, hash('sha256', $value))}.
 *
 * <h2>Expiry</h2>
 * Derived from {@code created_at + expiration}; the {@code expires_at} column is
 * never written, exactly as Sanctum leaves it (A14 / D-003).
 */
@Service
public class SanctumTokenService {

    private static final Logger log = LoggerFactory.getLogger(SanctumTokenService.class);

    /** {@code Str::random(40)} — Sanctum's token secret length. */
    private static final int SECRET_LENGTH = 40;

    /** Character set of Laravel's {@code Str::random}. */
    private static final String ALPHABET =
            "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789";

    /** Sanctum's default ability set, stored as a JSON array string. */
    private static final String DEFAULT_ABILITIES = "[\"*\"]";

    private final PersonalAccessTokenRepository tokenRepository;
    private final AuthProperties authProperties;
    private final SecureRandom secureRandom = new SecureRandom();

    public SanctumTokenService(PersonalAccessTokenRepository tokenRepository,
                               AuthProperties authProperties) {
        this.tokenRepository = tokenRepository;
        this.authProperties = authProperties;
    }

    /** A freshly issued token: the row, plus the plaintext shown to the client once. */
    public record IssuedToken(PersonalAccessToken token, String plainTextToken) {
    }

    /**
     * Creates a token for a user, equivalent to
     * {@code $user->createToken('auth-token')}.
     *
     * @return the persisted row and the {@code "{id}|{secret}"} string
     */
    @Transactional
    public IssuedToken createToken(Long userId) {
        String secret = generateSecret();

        PersonalAccessToken token = new PersonalAccessToken(
                userId,
                authProperties.tokenName(),
                sha256Hex(secret),
                DEFAULT_ABILITIES);

        PersonalAccessToken saved = tokenRepository.save(token);
        return new IssuedToken(saved, saved.getId() + "|" + secret);
    }

    /**
     * Verifies a bearer token, ignoring expiry.
     *
     * <p>Used by the refresh endpoint, which deliberately accepts expired tokens:
     * {@code AuthService::refreshToken} looks the row up and validates the hash
     * without any age check.
     */
    @Transactional(readOnly = true)
    public Optional<PersonalAccessToken> findValidToken(String bearerToken) {
        if (bearerToken == null || bearerToken.isBlank()) {
            return Optional.empty();
        }

        // Split on the FIRST '|' only. Sanctum uses explode('|', $token, 2);
        // the source's AuthService uses a 2-part explode and rejects anything
        // else, so a secret containing '|' would be mis-parsed there — our
        // generated alphabet excludes it, so the cases coincide.
        int separator = bearerToken.indexOf('|');
        if (separator <= 0 || separator == bearerToken.length() - 1) {
            return Optional.empty();
        }

        String idPart = bearerToken.substring(0, separator);
        String secret = bearerToken.substring(separator + 1);

        long tokenId;
        try {
            tokenId = Long.parseLong(idPart);
        } catch (NumberFormatException e) {
            return Optional.empty();
        }

        return tokenRepository.findById(tokenId)
                .filter(stored -> constantTimeEquals(stored.getToken(), sha256Hex(secret)));
    }

    /**
     * Verifies a bearer token <em>and</em> enforces expiry — the normal
     * authentication path, equivalent to the {@code auth:sanctum} guard.
     */
    @Transactional(readOnly = true)
    public Optional<PersonalAccessToken> authenticate(String bearerToken) {
        return findValidToken(bearerToken)
                .filter(token -> !token.isExpired(authProperties.tokenExpirationMinutes(), Instant.now()));
    }

    /** Revokes a single token — {@code $user->currentAccessToken()->delete()}. */
    @Transactional
    public void revoke(PersonalAccessToken token) {
        tokenRepository.delete(token);
    }

    @Transactional
    public void revokeById(Long tokenId) {
        tokenRepository.deleteById(tokenId);
    }

    /**
     * Best-effort {@code last_used_at} stamp.
     *
     * <p>Sanctum updates this on every authenticated request. A failure here must
     * never fail the request itself, so errors are swallowed and logged.
     */
    @Transactional
    public void touch(Long tokenId) {
        try {
            tokenRepository.touchLastUsedAt(tokenId, Instant.now());
        } catch (RuntimeException e) {
            log.debug("Could not update last_used_at for token {}", tokenId, e);
        }
    }

    /** The configured lifetime in minutes, for expiry reporting on the auth endpoints. */
    public int expirationMinutes() {
        return authProperties.tokenExpirationMinutes();
    }

    // -------------------------------------------------------------------------

    private String generateSecret() {
        StringBuilder sb = new StringBuilder(SECRET_LENGTH);
        for (int i = 0; i < SECRET_LENGTH; i++) {
            sb.append(ALPHABET.charAt(secureRandom.nextInt(ALPHABET.length())));
        }
        return sb.toString();
    }

    /** {@code hash('sha256', $value)} — lowercase hex, 64 characters. */
    static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            // SHA-256 is mandated by the JLS; unreachable on any conformant JVM.
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    /** {@code hash_equals()} — comparison time must not leak the hash prefix. */
    private static boolean constantTimeEquals(String a, String b) {
        if (a == null || b == null) {
            return false;
        }
        return MessageDigest.isEqual(
                a.getBytes(StandardCharsets.UTF_8),
                b.getBytes(StandardCharsets.UTF_8));
    }
}
