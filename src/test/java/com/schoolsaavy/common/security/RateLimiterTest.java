package com.schoolsaavy.common.security;

import com.schoolsaavy.common.config.RateLimitProperties;
import com.schoolsaavy.common.exception.ApiExceptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Covers the rate limiting added by D-012 — a new restriction, since the PHP
 * application applies no {@code throttle} middleware anywhere.
 */
class RateLimiterTest {

    private static RateLimiter limiterWith(boolean enabled, int capacity) {
        return new RateLimiter(new RateLimitProperties(
                enabled,
                new RateLimitProperties.Bucket(capacity, 1),
                new RateLimitProperties.Bucket(capacity, 10),
                new RateLimitProperties.Bucket(capacity, 60)));
    }

    @Test
    @DisplayName("allows requests up to the configured capacity, then rejects with 429")
    void enforcesCapacity() {
        RateLimiter limiter = limiterWith(true, 3);

        for (int i = 1; i <= 3; i++) {
            int attempt = i;
            assertThatCode(() -> limiter.check(RateLimiter.Limit.LOGIN, "1.2.3.4:a@b.test"))
                    .as("attempt %d should be allowed", attempt)
                    .doesNotThrowAnyException();
        }

        assertThatThrownBy(() -> limiter.check(RateLimiter.Limit.LOGIN, "1.2.3.4:a@b.test"))
                .isInstanceOf(ApiExceptions.TooManyRequests.class)
                .hasMessageContaining("Too many login attempts");
    }

    @Test
    @DisplayName("budgets are per key, so one caller cannot exhaust another's")
    void budgetsAreIsolatedPerKey() {
        RateLimiter limiter = limiterWith(true, 1);

        limiter.check(RateLimiter.Limit.LOGIN, "1.2.3.4:victim@b.test");
        assertThatThrownBy(() -> limiter.check(RateLimiter.Limit.LOGIN, "1.2.3.4:victim@b.test"))
                .isInstanceOf(ApiExceptions.TooManyRequests.class);

        // A different key — different IP or different account — is unaffected.
        assertThatCode(() -> limiter.check(RateLimiter.Limit.LOGIN, "5.6.7.8:victim@b.test"))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("budgets are per limit family, so login and OTP do not share a bucket")
    void budgetsAreIsolatedPerLimit() {
        RateLimiter limiter = limiterWith(true, 1);
        String key = "1.2.3.4:a@b.test";

        limiter.check(RateLimiter.Limit.LOGIN, key);

        assertThatCode(() -> limiter.check(RateLimiter.Limit.PASSWORD_OTP, key))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("disabling the feature makes check() a no-op")
    void disabledIsNoOp() {
        RateLimiter limiter = limiterWith(false, 1);

        assertThatCode(() -> {
            for (int i = 0; i < 100; i++) {
                limiter.check(RateLimiter.Limit.LOGIN, "1.2.3.4:a@b.test");
            }
        }).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("the 429 carries a machine-readable error code")
    void carriesErrorCode() {
        RateLimiter limiter = limiterWith(true, 1);
        limiter.check(RateLimiter.Limit.CONTACT_FORM, "k");

        assertThatThrownBy(() -> limiter.check(RateLimiter.Limit.CONTACT_FORM, "k"))
                .isInstanceOfSatisfying(ApiExceptions.TooManyRequests.class, e -> {
                    assertThat(e.getErrorCode()).isEqualTo("TOO_MANY_REQUESTS");
                    assertThat(e.getStatus().value()).isEqualTo(429);
                });
    }

    @Test
    @DisplayName("invalid configuration falls back to safe defaults rather than disabling limits")
    void configurationFallbacks() {
        RateLimitProperties props = new RateLimitProperties(true, null, null, null);

        assertThat(props.login().capacity()).isEqualTo(5);
        assertThat(props.passwordOtp().capacity()).isEqualTo(3);
        assertThat(props.contactForm().refillPeriodMinutes()).isEqualTo(60);

        // A zero or negative capacity would otherwise mean "reject everything".
        assertThat(new RateLimitProperties.Bucket(0, 0).capacity()).isEqualTo(5);
    }
}
