package com.schoolsaavy.common.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Settings for the response cache that replaces the PHP {@code api.cache}
 * middleware.
 *
 * @param emitDebugHeaders whether to emit {@code X-Cache-Status}, {@code X-Cache-Key}
 *        and {@code X-Cached-At}. The source emitted these unconditionally, so the
 *        default is {@code true} to preserve the contract.
 */
@ConfigurationProperties(prefix = "schoolsaavy.api-cache")
public record ApiCacheProperties(
        boolean enabled,
        int defaultTtlSeconds,
        boolean emitDebugHeaders
) {
    public ApiCacheProperties {
        if (defaultTtlSeconds <= 0) {
            defaultTtlSeconds = 300;
        }
    }
}
