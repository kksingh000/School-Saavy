package com.schoolsaavy.common.security;

import com.schoolsaavy.common.config.RateLimitProperties;
import com.schoolsaavy.common.exception.ApiExceptions;
import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.Bucket;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Token-bucket rate limiting for the unauthenticated endpoints (D-012 / A12).
 *
 * <h2>Scope of this implementation</h2>
 * Buckets are held <strong>in memory, per instance</strong>. With N application
 * instances behind a load balancer the effective limit is N × the configured
 * budget. That is a deliberate trade-off for now: the source has <em>no</em> limit
 * at all, so even a per-instance cap is strictly better, and an in-memory bucket
 * adds no Redis round-trip to the login path.
 *
 * <p>If a strict global limit is needed later, Bucket4j's Redis backend is a
 * drop-in replacement for the {@link #buckets} map.
 *
 * <p>Keys are caller-supplied — typically {@code clientIp + ":" + email} — so one
 * abusive source cannot lock out an unrelated account.
 */
@Component
public class RateLimiter {

    /** Bounded to stop an attacker growing the map without limit. */
    private static final int MAX_TRACKED_KEYS = 100_000;

    private final RateLimitProperties properties;
    private final Map<String, Bucket> buckets = new ConcurrentHashMap<>();

    public RateLimiter(RateLimitProperties properties) {
        this.properties = properties;
    }

    /** The endpoint families that carry a budget. */
    public enum Limit {
        LOGIN,
        PASSWORD_OTP,
        CONTACT_FORM
    }

    /**
     * Consumes one token, or throws.
     *
     * @param key a stable identifier for the caller, e.g. IP or IP + email
     * @throws ApiExceptions.TooManyRequests when the budget is exhausted (HTTP 429)
     */
    public void check(Limit limit, String key) {
        if (!properties.enabled()) {
            return;
        }

        // Shed the whole map rather than track unbounded keys. Crude, but the
        // alternative (an eviction policy) is not worth the machinery for a
        // safety net whose budgets refill within minutes anyway.
        if (buckets.size() > MAX_TRACKED_KEYS) {
            buckets.clear();
        }

        Bucket bucket = buckets.computeIfAbsent(limit.name() + ":" + key, k -> newBucket(limit));

        if (!bucket.tryConsume(1)) {
            throw new ApiExceptions.TooManyRequests(messageFor(limit));
        }
    }

    private Bucket newBucket(Limit limit) {
        RateLimitProperties.Bucket config = switch (limit) {
            case LOGIN -> properties.login();
            case PASSWORD_OTP -> properties.passwordOtp();
            case CONTACT_FORM -> properties.contactForm();
        };

        Duration window = Duration.ofMinutes(config.refillPeriodMinutes());
        return Bucket.builder()
                // Whole budget restored at once each window, rather than trickling
                // back token-by-token — matches how a "5 per minute" limit reads.
                .addLimit(Bandwidth.builder()
                        .capacity(config.capacity())
                        .refillIntervally(config.capacity(), window)
                        .build())
                .build();
    }

    private static String messageFor(Limit limit) {
        return switch (limit) {
            case LOGIN -> "Too many login attempts. Please try again later.";
            case PASSWORD_OTP -> "Too many password reset requests. Please try again later.";
            case CONTACT_FORM -> "Too many submissions. Please try again later.";
        };
    }
}
