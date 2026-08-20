package com.schoolsaavy.monitoring.service;

import com.schoolsaavy.common.exception.ApiExceptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Pins the scoped stream token that replaces the source's practice of putting the
 * caller's full API token in the RTMP URL (A43).
 *
 * <p>A token that verifies when it should not is a stranger watching a classroom,
 * so the forgery cases are covered as carefully as the happy path.
 */
class StreamTokenServiceTest {

    private static final String SECRET = "test-signing-key-not-a-real-secret";

    private StreamTokenService service;

    @BeforeEach
    void setUp() {
        service = new StreamTokenService(
                new StreamTokenProperties(SECRET, Duration.ofMinutes(5), "media.example.com"));
    }

    private StreamTokenService.IssuedToken issue() {
        return service.issue(11L, 7L, 42L, "stream-key-abc");
    }

    @Nested
    @DisplayName("Round trip")
    class RoundTrip {

        @Test
        @DisplayName("a freshly issued token verifies")
        void verifies() {
            assertThat(service.verify(issue().token())).isPresent();
        }

        @Test
        @DisplayName("the claims survive the round trip intact")
        void claimsPreserved() {
            var claims = service.verify(issue().token()).orElseThrow();

            assertThat(claims.userId()).isEqualTo(11L);
            assertThat(claims.schoolId()).isEqualTo(7L);
            assertThat(claims.cameraId()).isEqualTo(42L);
            assertThat(claims.streamKey()).isEqualTo("stream-key-abc");
        }

        @Test
        @DisplayName("the token expires after the configured TTL, not a day later")
        void shortLifetime() {
            var issued = issue();

            assertThat(issued.validFor()).isEqualTo(Duration.ofMinutes(5));
            assertThat(issued.expiresAt())
                    .as("the source cached the API token for 86,400s")
                    .isBefore(Instant.now().plus(Duration.ofMinutes(6)));
        }

        @Test
        @DisplayName("the token carries no API credential — only the stream claims")
        void carriesNoCredential() {
            String token = issue().token();

            // The whole point of A43: this string grants one camera for minutes,
            // not an account forever.
            assertThat(token).doesNotContain(SECRET);
            assertThat(service.verify(token).orElseThrow().streamKey())
                    .isEqualTo("stream-key-abc");
        }

        @Test
        @DisplayName("a token is URL-safe, so it survives being placed in a query string")
        void urlSafe() {
            assertThat(issue().token()).matches("^[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+$");
        }
    }

    @Nested
    @DisplayName("Forgery and tampering")
    class Forgery {

        @Test
        @DisplayName("a token signed with a different key is rejected")
        void wrongKey() {
            var other = new StreamTokenService(
                    new StreamTokenProperties("a-different-key", Duration.ofMinutes(5), "h"));

            assertThat(service.verify(other.issue(11L, 7L, 42L, "k").token())).isEmpty();
        }

        @Test
        @DisplayName("altering the payload invalidates the signature")
        void tamperedPayload() {
            String token = issue().token();
            String tampered = "X" + token.substring(1);

            assertThat(service.verify(tampered)).isEmpty();
        }

        @Test
        @DisplayName("altering the signature is rejected")
        void tamperedSignature() {
            String token = issue().token();
            int dot = token.lastIndexOf('.');
            String tampered = token.substring(0, dot + 1) + "AAAA";

            assertThat(service.verify(tampered)).isEmpty();
        }

        @Test
        @DisplayName("a token with no signature is rejected")
        void noSignature() {
            String token = issue().token();
            assertThat(service.verify(token.substring(0, token.lastIndexOf('.')))).isEmpty();
        }

        @Test
        @DisplayName("an empty signature is rejected")
        void emptySignature() {
            String token = issue().token();
            assertThat(service.verify(token.substring(0, token.lastIndexOf('.') + 1))).isEmpty();
        }

        @Test
        @DisplayName("arbitrary strings are rejected without throwing")
        void garbage() {
            assertThat(service.verify("not-a-token")).isEmpty();
            assertThat(service.verify("...")).isEmpty();
            assertThat(service.verify("!!!.???")).isEmpty();
            assertThat(service.verify("")).isEmpty();
            assertThat(service.verify(null)).isEmpty();
        }

        @Test
        @DisplayName("a well-formed but expired token is rejected")
        void expired() {
            var expiring = new StreamTokenService(
                    new StreamTokenProperties(SECRET, Duration.ofSeconds(-1), "h"));

            // Issued already past its expiry — the signature is valid, the token
            // is not.
            assertThat(service.verify(expiring.issue(11L, 7L, 42L, "k").token())).isEmpty();
        }
    }

    @Nested
    @DisplayName("Configuration")
    class Config {

        @Test
        @DisplayName("an unset signing key refuses to issue rather than signing with nothing")
        void refusesWithoutSecret() {
            var unconfigured = new StreamTokenService(
                    new StreamTokenProperties(null, Duration.ofMinutes(5), "h"));

            assertThatThrownBy(() -> unconfigured.issue(1L, 1L, 1L, "k"))
                    .isInstanceOf(ApiExceptions.BusinessRule.class)
                    .hasMessageContaining("MEDIA_STREAM_SECRET");
        }

        @Test
        @DisplayName("a blank signing key is treated as unset")
        void refusesWithBlankSecret() {
            var unconfigured = new StreamTokenService(
                    new StreamTokenProperties("   ", Duration.ofMinutes(5), "h"));

            assertThatThrownBy(() -> unconfigured.issue(1L, 1L, 1L, "k"))
                    .isInstanceOf(ApiExceptions.BusinessRule.class);
        }
    }
}
