package com.schoolsaavy.communication.firebase;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * Firebase Cloud Messaging configuration.
 *
 * <p>Bound from {@code firebase.*}, which reads environment variables — nothing
 * here is hard-coded (Rule 6). The service-account file is referenced by path and
 * never inlined into configuration.
 *
 * <p>{@code enabled} defaults to {@code false} so a deployment without Firebase
 * credentials starts cleanly and logs what it would have sent, rather than failing
 * at the first notification. The source has no such switch: it throws from
 * {@code sendMessage()} when the project id or service-account file is missing,
 * which surfaces as a 500 on an unrelated request.
 *
 * @param projectId          {@code FIREBASE_PROJECT_ID}
 * @param serviceAccountPath {@code FIREBASE_SERVICE_ACCOUNT_PATH} — a filesystem
 *                           path to the JSON key, kept out of the image
 * @param enabled            whether to actually call Firebase
 * @param requestTimeout     per-message HTTP timeout
 * @param batchSize          messages per multicast batch; FCM v1 sends one HTTP
 *                           request per token, so this bounds concurrency rather
 *                           than payload size
 */
@ConfigurationProperties(prefix = "firebase")
public record FirebaseProperties(
        String projectId,
        String serviceAccountPath,
        @DefaultValue("false") boolean enabled,
        @DefaultValue("10s") Duration requestTimeout,
        @DefaultValue("100") int batchSize
) {

    /** Whether the client has everything it needs to actually send. */
    public boolean isUsable() {
        return enabled
                && projectId != null && !projectId.isBlank()
                && serviceAccountPath != null && !serviceAccountPath.isBlank();
    }

    /** The FCM v1 send endpoint for this project. */
    public String sendUrl() {
        return "https://fcm.googleapis.com/v1/projects/" + projectId + "/messages:send";
    }
}
