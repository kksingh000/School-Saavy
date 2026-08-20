package com.schoolsaavy.common.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Rate-limit budgets for the unauthenticated endpoints (D-012 / A12).
 *
 * <p>The PHP application applies no {@code throttle} middleware anywhere, leaving
 * login, the password-reset OTP and the public contact form open to credential
 * stuffing and mail-bombing. These limits are generous enough not to affect
 * legitimate use, and the whole feature can be switched off with
 * {@code schoolsaavy.rate-limit.enabled=false}.
 *
 * @param capacity     requests allowed per window, per client key
 * @param refillPeriodMinutes window length in minutes
 */
@ConfigurationProperties(prefix = "schoolsaavy.rate-limit")
public record RateLimitProperties(
        boolean enabled,
        Bucket login,
        Bucket passwordOtp,
        Bucket contactForm
) {

    public record Bucket(int capacity, int refillPeriodMinutes) {
        public Bucket {
            if (capacity <= 0) {
                capacity = 5;
            }
            if (refillPeriodMinutes <= 0) {
                refillPeriodMinutes = 1;
            }
        }
    }

    public RateLimitProperties {
        if (login == null) {
            login = new Bucket(5, 1);
        }
        if (passwordOtp == null) {
            passwordOtp = new Bucket(3, 10);
        }
        if (contactForm == null) {
            contactForm = new Bucket(3, 60);
        }
    }
}
