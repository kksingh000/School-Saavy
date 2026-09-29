package com.schoolsaavy.communication.firebase;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.auth.oauth2.GoogleCredentials;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Sends push notifications through Firebase Cloud Messaging HTTP v1.
 *
 * <p>Ports {@code App\Services\FirebaseService}. Only the send paths that are
 * actually used are implemented: {@code sendToToken} and {@code sendToTokens}.
 * The topic methods ({@code sendToTopic}, {@code subscribeToTopic},
 * {@code unsubscribeFromTopic}) and the three {@code get*Topic()} helpers are
 * <b>dead code</b> in the source — nothing calls them — so they are not carried
 * over. Recorded as A33.
 *
 * <h2>Failure is data, not an exception</h2>
 * A send that fails returns a {@link Result} describing the failure rather than
 * throwing. One unreachable device must not abort a school-wide notification, and
 * the per-device outcome has to be recorded against its delivery row either way.
 *
 * <h2>Disabled by default</h2>
 * With no credentials configured the client logs what it would have sent and
 * reports a skip. The source throws instead, turning a missing environment
 * variable into a 500 on whatever request happened to trigger a notification.
 */
@Component
public class FirebaseMessagingClient {

    private static final Logger log = LoggerFactory.getLogger(FirebaseMessagingClient.class);

    private static final String MESSAGING_SCOPE =
            "https://www.googleapis.com/auth/firebase.messaging";

    /** FCM's own error code for a token that is no longer valid. */
    private static final String UNREGISTERED = "UNREGISTERED";
    private static final String INVALID_ARGUMENT = "INVALID_ARGUMENT";

    private final FirebaseProperties properties;
    /**
     * A65: built on first use, not in the constructor.
     *
     * <p>Eagerly calling {@code builder.build()} created the outbound HTTP client
     * — connection pool, selector threads and all — at application startup, even
     * with {@code FIREBASE_ENABLED=false}. An integration that is switched off
     * should cost nothing, and on a host where the JDK's HTTP client cannot open
     * its loopback selector this took down the entire application at startup
     * with an error naming a Firebase bean.
     *
     * <p>The {@code credentials} field below was already lazy for the same
     * reason; this makes the client consistent with it.
     */
    private final RestClient.Builder restClientBuilder;
    private volatile RestClient restClient;
    private final ObjectMapper objectMapper;

    /**
     * Lazily initialised, and shared: {@code GoogleCredentials} refreshes its own
     * access token, so building one per send would mint a new OAuth token every
     * message. The source does exactly that.
     */
    private volatile GoogleCredentials credentials;

    public FirebaseMessagingClient(FirebaseProperties properties,
                                   RestClient.Builder restClientBuilder,
                                   ObjectMapper objectMapper) {
        this.properties = properties;
        this.restClientBuilder = restClientBuilder;
        this.objectMapper = objectMapper;
    }

    /**
     * The HTTP client, built on first use.
     *
     * <p>Double-checked locking rather than a plain lazy field: several
     * scheduled sweeps can call this concurrently, and building two clients
     * would mean two connection pools.
     */
    private RestClient http() {
        RestClient local = restClient;
        if (local == null) {
            synchronized (this) {
                local = restClient;
                if (local == null) {
                    local = restClientBuilder.build();
                    restClient = local;
                }
            }
        }
        return local;
    }

    /**
     * The outcome of one send.
     *
     * @param success      whether FCM accepted the message
     * @param messageId    FCM's message name, when accepted
     * @param error        a human-readable reason, when not
     * @param errorCode    FCM's machine-readable code, when available
     * @param tokenExpired whether the device token should be deactivated
     * @param raw          the parsed response, stored on the delivery row
     */
    public record Result(
            boolean success,
            String messageId,
            String error,
            String errorCode,
            boolean tokenExpired,
            Map<String, Object> raw
    ) {
        static Result ok(String messageId, Map<String, Object> raw) {
            return new Result(true, messageId, null, null, false, raw);
        }

        static Result failure(String error, String errorCode, boolean tokenExpired,
                              Map<String, Object> raw) {
            return new Result(false, null, error, errorCode, tokenExpired, raw);
        }
    }

    /** Whether sends will actually reach Firebase. */
    public boolean isEnabled() {
        return properties.isUsable();
    }

    /**
     * Sends one notification to one device token.
     *
     * <p>Never throws: every failure mode — misconfiguration, transport error, an
     * FCM rejection — comes back as an unsuccessful {@link Result}.
     */
    public Result sendToToken(String token, String title, String body, Map<String, ?> data) {
        if (token == null || token.isBlank()) {
            return Result.failure("Device token is required", "MISSING_TOKEN", false, Map.of());
        }

        if (!isEnabled()) {
            // Deliberately informative: this is the state a deployment without
            // Firebase credentials runs in, and it should be obvious in the log.
            log.info("Firebase disabled — would have sent \"{}\" to token ending {}",
                    title, tail(token));
            return Result.failure("Firebase is not configured", "FIREBASE_DISABLED", false, Map.of());
        }

        FcmMessage message = FcmMessage.forToken(token, title, body, data);

        try {
            String accessToken = accessToken();

            Map<String, Object> response = http().post()
                    .uri(properties.sendUrl())
                    .header("Authorization", "Bearer " + accessToken)
                    .header("Content-Type", "application/json; UTF-8")
                    .body(message)
                    .retrieve()
                    .body(RESPONSE_TYPE);

            String messageId = response == null ? null : String.valueOf(response.get("name"));
            return Result.ok(messageId, response == null ? Map.of() : response);

        } catch (RestClientResponseException e) {
            return interpret(e, token);
        } catch (IOException e) {
            log.error("Firebase credentials could not be loaded", e);
            return Result.failure("Firebase credentials unavailable: " + e.getMessage(),
                    "CREDENTIALS_ERROR", false, Map.of());
        } catch (RuntimeException e) {
            log.error("Firebase send failed for token ending {}", tail(token), e);
            return Result.failure(e.getMessage(), "TRANSPORT_ERROR", false, Map.of());
        }
    }

    /**
     * Sends the same notification to many tokens.
     *
     * <p>FCM v1 has no true multicast — the legacy batch endpoint is retired — so
     * this is one request per token, exactly as the source does it. Results come
     * back in the order the tokens were given, so callers can pair them with their
     * delivery rows positionally.
     */
    public List<Result> sendToTokens(List<String> tokens, String title, String body,
                                     Map<String, ?> data) {
        return tokens.stream()
                .map(token -> sendToToken(token, title, body, data))
                .toList();
    }

    // -------------------------------------------------------------------------

    private static final org.springframework.core.ParameterizedTypeReference<Map<String, Object>>
            RESPONSE_TYPE = new org.springframework.core.ParameterizedTypeReference<>() {};

    /**
     * Turns an FCM error response into a {@link Result}.
     *
     * <p>{@code UNREGISTERED} and {@code INVALID_ARGUMENT} on a token mean the
     * device is gone; the caller deactivates it so the next send skips it. Without
     * that, a reinstalled app leaves a dead token failing on every notification
     * forever — which is what the source does.
     */
    private Result interpret(RestClientResponseException e, String token) {
        Map<String, Object> body = parseBody(e.getResponseBodyAsString());
        String code = errorStatus(body);
        boolean expired = UNREGISTERED.equals(code)
                || (INVALID_ARGUMENT.equals(code) && e.getStatusCode().value() == 400);

        log.warn("Firebase rejected a message for token ending {}: {} {}",
                tail(token), e.getStatusCode().value(), code);

        return Result.failure(
                "Firebase rejected the message: " + e.getStatusCode().value() + " " + code,
                code, expired, body);
    }

    private Map<String, Object> parseBody(String raw) {
        if (raw == null || raw.isBlank()) {
            return Map.of();
        }
        try {
            return objectMapper.readValue(raw, RESPONSE_MAP);
        } catch (Exception e) {
            // A non-JSON error body is still worth keeping verbatim.
            Map<String, Object> fallback = new LinkedHashMap<>();
            fallback.put("raw", raw);
            return fallback;
        }
    }

    private static final com.fasterxml.jackson.core.type.TypeReference<Map<String, Object>>
            RESPONSE_MAP = new com.fasterxml.jackson.core.type.TypeReference<>() {};

    /** Digs {@code error.status} out of FCM's error envelope. */
    @SuppressWarnings("unchecked")
    private static String errorStatus(Map<String, Object> body) {
        Object error = body.get("error");
        if (error instanceof Map<?, ?> map) {
            Object status = ((Map<String, Object>) map).get("status");
            if (status != null) {
                return String.valueOf(status);
            }
        }
        return "UNKNOWN";
    }

    /**
     * A short-lived OAuth access token for the service account.
     *
     * <p>{@code GoogleCredentials} caches and refreshes internally, so this is
     * cheap after the first call.
     */
    private String accessToken() throws IOException {
        GoogleCredentials current = credentials;
        if (current == null) {
            synchronized (this) {
                current = credentials;
                if (current == null) {
                    try (InputStream in = new FileInputStream(properties.serviceAccountPath())) {
                        current = GoogleCredentials.fromStream(in)
                                .createScoped(List.of(MESSAGING_SCOPE));
                    }
                    credentials = current;
                }
            }
        }
        current.refreshIfExpired();
        return current.getAccessToken().getTokenValue();
    }

    /** Last six characters of a token — enough to correlate, not enough to use. */
    private static String tail(String token) {
        return token.length() <= 6 ? "******" : "…" + token.substring(token.length() - 6);
    }
}
