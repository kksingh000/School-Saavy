package com.schoolsaavy.monitoring.service;

import com.schoolsaavy.common.exception.ApiExceptions;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Optional;

/**
 * Issues and verifies short-lived, scoped tokens for camera streams.
 *
 * <h2>A43 — the source puts the user's API token in the stream URL</h2>
 * {@code MediaController::getStreamingCredentials()} builds:
 *
 * <pre>{@code
 * $token = /* the caller's Sanctum bearer token *\/;
 * $rtmpUrl = "rtmp://{$mediaServerUrl}/live/{$streamKey}?token={$encodedToken}";
 * }</pre>
 *
 * <p>and caches it for 86,400 seconds. That places the caller's <b>full API
 * credential</b> — which can read fees, attendance, everything — into:
 * <ul>
 *   <li>a URL, where it is written to media-server access logs verbatim;</li>
 *   <li>any proxy or CDN log between client and server;</li>
 *   <li>anywhere a parent shares or screenshots a stream link;</li>
 *   <li>the response body, alongside the note "Keep it secure!".</li>
 * </ul>
 *
 * <p>The token is then validated with {@code PersonalAccessToken::findToken()},
 * confirming it really is the full API token and not a derived one.
 *
 * <h2>What this issues instead</h2>
 * An opaque, HMAC-signed token that carries only what stream authorisation needs —
 * user, camera, stream key and an expiry — and <b>grants nothing else</b>. Leaking
 * it exposes one camera for minutes rather than one account forever.
 *
 * <p>Both sides of the exchange are ported here, so the change is self-consistent:
 * this service issues the token and {@code MediaController.validateStream} verifies
 * it through {@link #verify}. The media server is a pass-through and needs no
 * change. The signing key is read from configuration and never hard-coded (Rule 6).
 */
@Service
public class StreamTokenService {

    private static final Logger log = LoggerFactory.getLogger(StreamTokenService.class);

    private static final String HMAC_ALGORITHM = "HmacSHA256";
    private static final String VERSION = "v1";
    private static final Base64.Encoder ENCODER = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder DECODER = Base64.getUrlDecoder();

    private final StreamTokenProperties properties;

    public StreamTokenService(StreamTokenProperties properties) {
        this.properties = properties;
    }

    /** What a verified stream token asserts. */
    public record StreamClaims(
            Long userId,
            Long schoolId,
            Long cameraId,
            String streamKey,
            Instant expiresAt
    ) {
        public boolean isExpired(Instant at) {
            return at.isAfter(expiresAt);
        }
    }

    /** An issued token and when it stops working. */
    public record IssuedToken(String token, Instant expiresAt, Duration validFor) {
    }

    /**
     * Issues a token for one user to watch one camera.
     *
     * <p>The lifetime is deliberately short — long enough to start a stream, not
     * long enough for a leaked URL to matter. The source's equivalent lasted a day.
     */
    public IssuedToken issue(Long userId, Long schoolId, Long cameraId, String streamKey) {
        Instant expiresAt = Instant.now().plus(properties.ttl());

        String payload = String.join("|",
                VERSION,
                String.valueOf(userId),
                String.valueOf(schoolId),
                String.valueOf(cameraId),
                streamKey,
                String.valueOf(expiresAt.getEpochSecond()));

        String encodedPayload = ENCODER.encodeToString(payload.getBytes(StandardCharsets.UTF_8));
        String signature = sign(encodedPayload);

        return new IssuedToken(encodedPayload + "." + signature, expiresAt, properties.ttl());
    }

    /**
     * Verifies a token and returns what it asserts.
     *
     * <p>Returns empty for anything that does not verify — bad signature, wrong
     * shape, expired. The caller turns that into a refusal; distinguishing the
     * reasons to the caller would help an attacker probe.
     */
    public Optional<StreamClaims> verify(String token) {
        if (token == null || token.isBlank()) {
            return Optional.empty();
        }

        int separator = token.lastIndexOf('.');
        if (separator <= 0 || separator == token.length() - 1) {
            return Optional.empty();
        }

        String encodedPayload = token.substring(0, separator);
        String presentedSignature = token.substring(separator + 1);

        // Constant-time comparison: a byte-by-byte early exit leaks how much of a
        // forged signature was correct, which is enough to forge one byte at a time.
        if (!MessageDigest.isEqual(
                sign(encodedPayload).getBytes(StandardCharsets.UTF_8),
                presentedSignature.getBytes(StandardCharsets.UTF_8))) {
            log.debug("Stream token signature did not verify");
            return Optional.empty();
        }

        String payload;
        try {
            payload = new String(DECODER.decode(encodedPayload), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }

        String[] parts = payload.split("\\|", -1);
        if (parts.length != 6 || !VERSION.equals(parts[0])) {
            return Optional.empty();
        }

        try {
            Instant expiresAt = Instant.ofEpochSecond(Long.parseLong(parts[5]));
            if (Instant.now().isAfter(expiresAt)) {
                log.debug("Stream token expired at {}", expiresAt);
                return Optional.empty();
            }
            return Optional.of(new StreamClaims(
                    Long.parseLong(parts[1]),
                    Long.parseLong(parts[2]),
                    Long.parseLong(parts[3]),
                    parts[4],
                    expiresAt));
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }

    private String sign(String encodedPayload) {
        if (properties.secret() == null || properties.secret().isBlank()) {
            // Refuses rather than signing with an empty key, which would make every
            // token forgeable by anyone who noticed.
            throw new ApiExceptions.BusinessRule(
                    "Stream token signing key is not configured. Set MEDIA_STREAM_SECRET.");
        }
        try {
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            mac.init(new SecretKeySpec(
                    properties.secret().getBytes(StandardCharsets.UTF_8), HMAC_ALGORITHM));
            return ENCODER.encodeToString(
                    mac.doFinal(encodedPayload.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.GeneralSecurityException e) {
            throw new IllegalStateException("HMAC-SHA256 unavailable", e);
        }
    }
}
