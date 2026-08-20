package com.schoolsaavy.common.security;

import com.schoolsaavy.common.config.AuthProperties;
import com.schoolsaavy.identity.domain.PersonalAccessToken;
import com.schoolsaavy.identity.repository.PersonalAccessTokenRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Verifies that token issuance and verification are byte-compatible with Laravel
 * Sanctum, which is what lets already-issued client tokens keep working (D-001).
 */
class SanctumTokenServiceTest {

    private static final int EXPIRATION_MINUTES = 1440;

    private PersonalAccessTokenRepository repository;
    private SanctumTokenService service;

    @BeforeEach
    void setUp() {
        repository = mock(PersonalAccessTokenRepository.class);
        service = new SanctumTokenService(
                repository,
                new AuthProperties(EXPIRATION_MINUTES, "auth-token", 12));
    }

    /** Sanctum stores {@code hash('sha256', $secret)} — lowercase hex. */
    private static String sha256Hex(String value) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
    }

    private PersonalAccessToken storedToken(long id, String secret, Instant createdAt) throws Exception {
        PersonalAccessToken token = new PersonalAccessToken(7L, "auth-token", sha256Hex(secret), "[\"*\"]");
        token.setId(id);
        token.setCreatedAt(createdAt);
        return token;
    }

    @Nested
    @DisplayName("Issuance")
    class Issuance {

        @Test
        @DisplayName("returns '{id}|{secret}' and stores only the SHA-256 of the secret")
        void tokenFormatAndStorage() throws Exception {
            when(repository.save(any(PersonalAccessToken.class))).thenAnswer(inv -> {
                PersonalAccessToken t = inv.getArgument(0);
                t.setId(42L);
                return t;
            });

            var issued = service.createToken(7L);
            ArgumentCaptor<PersonalAccessToken> captor =
                    ArgumentCaptor.forClass(PersonalAccessToken.class);
            org.mockito.Mockito.verify(repository).save(captor.capture());

            String plain = issued.plainTextToken();
            assertThat(plain).startsWith("42|");

            String secret = plain.substring(plain.indexOf('|') + 1);
            assertThat(secret).as("Str::random(40)").hasSize(40);

            // The plaintext must never be persisted.
            assertThat(captor.getValue().getToken())
                    .isEqualTo(sha256Hex(secret))
                    .hasSize(64)
                    .isNotEqualTo(secret);
        }

        @Test
        @DisplayName("records the configured token name and Sanctum's default abilities")
        void metadata() {
            when(repository.save(any(PersonalAccessToken.class))).thenAnswer(inv -> {
                PersonalAccessToken t = inv.getArgument(0);
                t.setId(1L);
                return t;
            });

            var issued = service.createToken(7L);

            assertThat(issued.token().getName()).isEqualTo("auth-token");
            assertThat(issued.token().getAbilities()).isEqualTo("[\"*\"]");
            assertThat(issued.token().getTokenableType()).isEqualTo("App\\Models\\User");
            assertThat(issued.token().getTokenableId()).isEqualTo(7L);
        }

        @Test
        @DisplayName("expires_at is left null, as Sanctum leaves it")
        void doesNotPopulateExpiresAt() {
            when(repository.save(any(PersonalAccessToken.class))).thenAnswer(inv -> {
                PersonalAccessToken t = inv.getArgument(0);
                t.setId(1L);
                return t;
            });

            assertThat(service.createToken(7L).token().getExpiresAt()).isNull();
        }

        @Test
        @DisplayName("secrets are drawn from Str::random's alphanumeric alphabet")
        void secretAlphabet() {
            when(repository.save(any(PersonalAccessToken.class))).thenAnswer(inv -> {
                PersonalAccessToken t = inv.getArgument(0);
                t.setId(1L);
                return t;
            });

            for (int i = 0; i < 50; i++) {
                String plain = service.createToken(7L).plainTextToken();
                String secret = plain.substring(plain.indexOf('|') + 1);
                // A '|' in the secret would break the split on the PHP side.
                assertThat(secret).matches("[A-Za-z0-9]{40}");
            }
        }
    }

    @Nested
    @DisplayName("Verification")
    class Verification {

        @Test
        @DisplayName("accepts a token whose secret hashes to the stored value")
        void acceptsMatchingSecret() throws Exception {
            PersonalAccessToken stored = storedToken(42L, "s3cret", Instant.now());
            when(repository.findById(42L)).thenReturn(Optional.of(stored));

            assertThat(service.findValidToken("42|s3cret")).contains(stored);
        }

        @Test
        @DisplayName("rejects a valid id paired with the wrong secret")
        void rejectsWrongSecret() throws Exception {
            when(repository.findById(42L))
                    .thenReturn(Optional.of(storedToken(42L, "s3cret", Instant.now())));

            assertThat(service.findValidToken("42|wrong")).isEmpty();
        }

        @Test
        @DisplayName("rejects an unknown token id")
        void rejectsUnknownId() {
            when(repository.findById(anyLong())).thenReturn(Optional.empty());

            assertThat(service.findValidToken("999|whatever")).isEmpty();
        }

        @ParameterizedTest(name = "rejects malformed token: \"{0}\"")
        @ValueSource(strings = {
                "",                 // empty
                "   ",              // blank
                "no-separator",     // missing '|'
                "|secret-only",     // empty id
                "42|",              // empty secret
                "abc|secret",       // non-numeric id
        })
        @DisplayName("rejects malformed token strings without hitting the database")
        void rejectsMalformed(String malformed) {
            assertThat(service.findValidToken(malformed)).isEmpty();
            org.mockito.Mockito.verifyNoInteractions(repository);
        }

        @Test
        @DisplayName("splits on the first '|' only, so a secret containing '|' still resolves")
        void splitsOnFirstSeparatorOnly() throws Exception {
            when(repository.findById(42L))
                    .thenReturn(Optional.of(storedToken(42L, "a|b", Instant.now())));

            assertThat(service.findValidToken("42|a|b")).isPresent();
        }

        @Test
        @DisplayName("a null token is rejected rather than throwing")
        void rejectsNull() {
            assertThat(service.findValidToken(null)).isEmpty();
        }
    }

    @Nested
    @DisplayName("Expiry — derived from created_at, never from expires_at")
    class Expiry {

        @Test
        @DisplayName("authenticate() accepts a token inside its lifetime")
        void acceptsFreshToken() throws Exception {
            Instant createdAt = Instant.now().minus(60, ChronoUnit.MINUTES);
            when(repository.findById(42L))
                    .thenReturn(Optional.of(storedToken(42L, "s3cret", createdAt)));

            assertThat(service.authenticate("42|s3cret")).isPresent();
        }

        @Test
        @DisplayName("authenticate() rejects a token past created_at + expiration")
        void rejectsExpiredToken() throws Exception {
            Instant createdAt = Instant.now().minus(EXPIRATION_MINUTES + 1, ChronoUnit.MINUTES);
            when(repository.findById(42L))
                    .thenReturn(Optional.of(storedToken(42L, "s3cret", createdAt)));

            assertThat(service.authenticate("42|s3cret")).isEmpty();
        }

        @Test
        @DisplayName("findValidToken() ignores expiry, so refresh can accept a stale token")
        void refreshPathIgnoresExpiry() throws Exception {
            Instant createdAt = Instant.now().minus(EXPIRATION_MINUTES + 1, ChronoUnit.MINUTES);
            when(repository.findById(42L))
                    .thenReturn(Optional.of(storedToken(42L, "s3cret", createdAt)));

            assertThat(service.findValidToken("42|s3cret"))
                    .as("the refresh endpoint deliberately accepts expired tokens")
                    .isPresent();
        }

        @Test
        @DisplayName("a token with a null created_at is treated as expired")
        void nullCreatedAtFailsClosed() throws Exception {
            when(repository.findById(42L))
                    .thenReturn(Optional.of(storedToken(42L, "s3cret", null)));

            assertThat(service.authenticate("42|s3cret")).isEmpty();
        }

        @Test
        @DisplayName("expiresAt() is exactly created_at + configured minutes")
        void expiresAtArithmetic() throws Exception {
            Instant createdAt = Instant.parse("2026-08-18T09:00:00Z");
            PersonalAccessToken token = storedToken(1L, "x", createdAt);

            assertThat(token.expiresAt(EXPIRATION_MINUTES))
                    .isEqualTo(Instant.parse("2026-08-19T09:00:00Z"));
        }
    }
}
