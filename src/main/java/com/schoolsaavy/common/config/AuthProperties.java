package com.schoolsaavy.common.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Authentication settings, mirroring Laravel Sanctum's configuration.
 *
 * @param tokenExpirationMinutes {@code SANCTUM_TOKEN_EXPIRATION}. Sanctum computes
 *        expiry from the token's {@code created_at} rather than storing an
 *        {@code expires_at}, so changing this value retroactively expires — or
 *        revives — already-issued tokens. That quirk is preserved (see A14).
 * @param tokenName name recorded in {@code personal_access_tokens.name}; the source
 *        always passes {@code "auth-token"}.
 * @param bcryptRounds must stay at 12 so hashes written by this application are
 *        indistinguishable from ones Laravel wrote.
 */
@ConfigurationProperties(prefix = "schoolsaavy.auth")
public record AuthProperties(
        int tokenExpirationMinutes,
        String tokenName,
        int bcryptRounds
) {
    public AuthProperties {
        if (tokenExpirationMinutes <= 0) {
            tokenExpirationMinutes = 1440;
        }
        if (tokenName == null || tokenName.isBlank()) {
            tokenName = "auth-token";
        }
        if (bcryptRounds < 4 || bcryptRounds > 31) {
            bcryptRounds = 12;
        }
    }
}
