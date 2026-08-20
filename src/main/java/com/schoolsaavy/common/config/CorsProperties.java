package com.schoolsaavy.common.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

/**
 * CORS settings, mirroring the source's {@code config/cors.php}.
 *
 * <p>Note that {@code allowedOrigins = ["*"]} and {@code allowCredentials = true}
 * are mutually exclusive under the CORS spec; {@link WebConfig} resolves this by
 * switching to origin patterns when credentials are enabled.
 */
@ConfigurationProperties(prefix = "schoolsaavy.cors")
public record CorsProperties(
        List<String> allowedOrigins,
        List<String> allowedMethods,
        List<String> allowedHeaders,
        boolean allowCredentials,
        long maxAge
) {
    public CorsProperties {
        if (allowedOrigins == null || allowedOrigins.isEmpty()) {
            allowedOrigins = List.of("*");
        }
        if (allowedMethods == null || allowedMethods.isEmpty()) {
            allowedMethods = List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS");
        }
        if (allowedHeaders == null || allowedHeaders.isEmpty()) {
            allowedHeaders = List.of("*");
        }
        if (maxAge <= 0) {
            maxAge = 3600;
        }
    }
}
