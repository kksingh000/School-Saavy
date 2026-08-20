package com.schoolsaavy.communication.service;

import com.schoolsaavy.communication.domain.Notification;
import com.schoolsaavy.communication.domain.NotificationDelivery;
import com.schoolsaavy.communication.domain.NotificationStatus;
import com.schoolsaavy.communication.firebase.FirebaseMessagingClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Delivers a notification to every device its audience has registered.
 *
 * <p>Ports the send half of {@code NotificationService}. The sequence:
 *
 * <ol>
 *   <li>Resolve the audience.</li>
 *   <li>Look up their active device tokens — one batched query, not one per
 *       recipient.</li>
 *   <li>Write a {@code pending} delivery row per token, and commit.</li>
 *   <li>Call Firebase per token, committing each outcome on its own.</li>
 *   <li>Roll the outcomes up onto the notification.</li>
 * </ol>
 *
 * <h2>Why delivery rows commit before the network calls</h2>
 * A school-wide send is hundreds of HTTP requests taking tens of seconds. Holding
 * one transaction open across all of them would pin a database connection for the
 * duration and roll back every recorded delivery if the last call failed. Rows are
 * committed first and updated individually as results arrive, so a crash mid-send
 * leaves accurate {@code pending} rows the retry endpoint can pick up.
 *
 * <p>This is the opposite choice from {@code PaymentService}, deliberately: there
 * the work was three row updates and atomicity was both cheap and valuable; here
 * the work is network I/O and atomicity is unobtainable — Firebase cannot be
 * rolled back.
 *
 * <p>The transaction boundaries themselves live in {@link NotificationDeliveryWriter},
 * because Spring's {@code @Transactional} does not apply to self-invoked methods.
 */
@Service
public class NotificationSender {

    private static final Logger log = LoggerFactory.getLogger(NotificationSender.class);

    private final NotificationDeliveryWriter writer;
    private final FirebaseMessagingClient firebase;

    public NotificationSender(NotificationDeliveryWriter writer,
                              FirebaseMessagingClient firebase) {
        this.writer = writer;
        this.firebase = firebase;
    }

    /** What a send did, for the caller's response and the logs. */
    public record SendReport(
            long notificationId,
            int recipients,
            int devices,
            int successful,
            int failed,
            NotificationStatus status
    ) {}

    /**
     * Sends a notification now.
     *
     * <p>To re-attempt a partially failed send use {@link #retryFailed}, which
     * touches only the deliveries that failed — calling this again would notify
     * everyone a second time.
     */
    public SendReport send(Notification notification) {
        NotificationDeliveryWriter.Prepared prepared = writer.prepare(notification);

        if (prepared.isEmpty()) {
            return writer.finalise(notification.getId(), prepared.recipients());
        }

        dispatch(notification, prepared.deliveries());

        SendReport report = writer.finalise(notification.getId(), prepared.recipients());
        log.info("Notification {} sent to {} device(s) across {} recipient(s): {} ok, {} failed",
                report.notificationId(), report.devices(), report.recipients(),
                report.successful(), report.failed());
        return report;
    }

    /**
     * Re-sends only the deliveries that failed.
     *
     * <p>Deliberately narrow: re-sending everything would notify people who
     * already received it.
     */
    public SendReport retryFailed(Notification notification) {
        List<NotificationDelivery> failed = writer.markForRetry(notification.getId());

        if (!failed.isEmpty()) {
            dispatch(notification, failed);
        }
        return writer.finalise(notification.getId(), notification.getTotalRecipients());
    }

    /**
     * Calls Firebase for each delivery and records the outcome.
     *
     * <p>Tokens Firebase reports as dead are retired afterwards rather than during
     * the loop, so the deactivation is not repeated for a token that appears on
     * several delivery rows.
     */
    private void dispatch(Notification notification, List<NotificationDelivery> pending) {
        Map<String, ?> data = payloadFor(notification);
        Set<String> expiredTokens = new HashSet<>();

        for (NotificationDelivery delivery : pending) {
            FirebaseMessagingClient.Result result = firebase.sendToToken(
                    delivery.getFirebaseToken(),
                    notification.getTitle(),
                    notification.getMessage(),
                    data);

            writer.record(delivery.getId(), result);

            if (result.tokenExpired()) {
                expiredTokens.add(delivery.getFirebaseToken());
            }
        }

        expiredTokens.forEach(writer::retireToken);
    }

    /**
     * The FCM data block.
     *
     * <p>Carries the notification's own {@code data} plus the fields the mobile
     * client routes on. {@code priority} is included deliberately: its presence is
     * what makes {@code FcmMessage} add {@code click_action}.
     */
    private static Map<String, Object> payloadFor(Notification notification) {
        Map<String, Object> payload = new LinkedHashMap<>();
        if (notification.getData() != null) {
            payload.putAll(notification.getData());
        }
        payload.put("notification_id", notification.getId());
        payload.put("type", notification.getType().getValue());
        payload.put("priority", notification.getPriority().getValue());
        if (notification.getActionUrl() != null) {
            payload.put("action_url", notification.getActionUrl());
        }
        return payload;
    }
}
