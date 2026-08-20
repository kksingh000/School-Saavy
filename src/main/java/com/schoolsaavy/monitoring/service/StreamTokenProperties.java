package com.schoolsaavy.monitoring.service;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * Configuration for camera stream tokens.
 *
 * @param secret     HMAC signing key, from {@code MEDIA_STREAM_SECRET}. No default
 *                   — an unset key makes every token forgeable, so
 *                   {@link StreamTokenService} refuses to sign rather than falling
 *                   back to something guessable.
 * @param ttl        how long an issued token stays valid. Five minutes is ample to
 *                   start a stream; the source's equivalent lasted 24 hours.
 * @param serverUrl  the media server host, e.g. {@code media.example.com}.
 */
@ConfigurationProperties(prefix = "media.stream")
public record StreamTokenProperties(
        String secret,
        @DefaultValue("5m") Duration ttl,
        String serverUrl
) {
}
