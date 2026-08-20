package com.schoolsaavy.communication.service;

import com.schoolsaavy.communication.domain.DeliveryStatus;
import com.schoolsaavy.communication.domain.Notification;
import com.schoolsaavy.communication.domain.NotificationDelivery;
import com.schoolsaavy.communication.domain.NotificationStatus;
import com.schoolsaavy.communication.domain.UserDeviceToken;
import com.schoolsaavy.communication.firebase.FirebaseMessagingClient;
import com.schoolsaavy.communication.repository.NotificationDeliveryRepository;
import com.schoolsaavy.communication.repository.NotificationRepository;
import com.schoolsaavy.communication.repository.UserDeviceTokenRepository;
import com.schoolsaavy.identity.domain.User;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The transactional units of a notification send.
 *
 * <p>A separate bean from {@link NotificationSender} on purpose. Spring's
 * {@code @Transactional} is applied by a proxy around the bean, so a method
 * calling another method <em>on itself</em> goes straight to the implementation
 * and never touches the proxy — the annotation is silently ignored. Since
 * {@code NotificationSender} orchestrates several distinct transactions in one
 * flow, those units have to live on a different bean to actually get them.
 *
 * <p>Each method here is one transaction boundary, and the boundaries are the
 * point: delivery rows commit before any network call, and each result commits on
 * its own, so a failure part-way through a school-wide send loses nothing already
 * recorded.
 */
@Service
public class NotificationDeliveryWriter {

    private static final Logger log = LoggerFactory.getLogger(NotificationDeliveryWriter.class);

    private final NotificationRepository notifications;
    private final NotificationDeliveryRepository deliveries;
    private final UserDeviceTokenRepository deviceTokens;
    private final NotificationAudienceResolver audienceResolver;

    public NotificationDeliveryWriter(NotificationRepository notifications,
                                      NotificationDeliveryRepository deliveries,
                                      UserDeviceTokenRepository deviceTokens,
                                      NotificationAudienceResolver audienceResolver) {
        this.notifications = notifications;
        this.deliveries = deliveries;
        this.deviceTokens = deviceTokens;
        this.audienceResolver = audienceResolver;
    }

    /** Delivery rows written, plus how many distinct people they cover. */
    public record Prepared(List<NotificationDelivery> deliveries, int recipients) {

        static Prepared empty() {
            return new Prepared(List.of(), 0);
        }

        public boolean isEmpty() {
            return deliveries.isEmpty();
        }
    }

    /**
     * Resolves the audience and writes one {@code pending} delivery per device.
     *
     * <p>A recipient with no registered device gets no delivery row — there is
     * nowhere to send. They still count as a recipient, so the totals distinguish
     * "nobody was addressed" from "nobody had a device".
     */
    @Transactional
    public Prepared prepare(Notification notification) {
        List<User> recipients = audienceResolver.resolve(notification);

        if (recipients.isEmpty()) {
            log.info("Notification {} resolved to no recipients", notification.getId());
            notification.setTotalRecipients(0);
            notification.setStatus(NotificationStatus.SENT);
            notification.setSentAt(LocalDateTime.now());
            notifications.save(notification);
            return Prepared.empty();
        }

        Map<Long, User> usersById = new LinkedHashMap<>();
        recipients.forEach(u -> usersById.put(u.getId(), u));

        // One query for every recipient's devices, not one per recipient.
        List<UserDeviceToken> tokens = deviceTokens.findActiveForUsers(usersById.keySet());

        List<NotificationDelivery> rows = new ArrayList<>(tokens.size());
        List<String> tokenValues = new ArrayList<>(tokens.size());

        for (UserDeviceToken token : tokens) {
            User user = usersById.get(token.getUser().getId());
            if (user == null) {
                continue;   // defensive; the batch query cannot return others
            }
            rows.add(new NotificationDelivery(notification, user, token.getFirebaseToken()));
            tokenValues.add(token.getFirebaseToken());
        }

        notification.setStatus(NotificationStatus.SENDING);
        notification.setTotalRecipients(recipients.size());
        // Snapshot of what we are about to send to, kept for forensics: a device
        // can rotate its token before anyone reads the failure.
        notification.setFirebaseTokens(tokenValues);
        notifications.save(notification);

        return new Prepared(deliveries.saveAll(rows), recipients.size());
    }

    /**
     * Records one device's outcome.
     *
     * <p>{@code REQUIRES_NEW} so each result stands alone: several hundred of
     * these run in sequence, and one failing must not discard the rest.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void record(Long deliveryId, FirebaseMessagingClient.Result result) {
        deliveries.findById(deliveryId).ifPresent(delivery -> {
            if (result.success()) {
                delivery.markSent(result.raw());
            } else {
                delivery.markFailed(result.error(), result.raw());
            }
            deliveries.save(delivery);
        });
    }

    /**
     * Retires a device token Firebase reported as dead.
     *
     * <p>The source never does this, so a reinstalled app leaves a token that
     * fails on every notification indefinitely (A35).
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void retireToken(String token) {
        int deactivated = deviceTokens.deactivateByFirebaseToken(token);
        if (deactivated > 0) {
            log.info("Deactivated {} device token row(s) rejected by Firebase", deactivated);
        }
    }

    /** Marks failed deliveries as being retried, before they are re-sent. */
    @Transactional
    public List<NotificationDelivery> markForRetry(Long notificationId) {
        List<NotificationDelivery> failed =
                deliveries.findByNotificationIdAndStatus(notificationId, DeliveryStatus.FAILED);

        failed.forEach(NotificationDelivery::recordRetry);
        return deliveries.saveAll(failed);
    }

    /**
     * Rolls the delivery outcomes up onto the notification.
     *
     * <p>Counts are read back from the delivery rows rather than accumulated in
     * memory, so a concurrent retry is reflected too.
     */
    @Transactional
    public NotificationSender.SendReport finalise(Long notificationId, int recipients) {
        Notification notification = notifications.findById(notificationId).orElseThrow();

        var counts = deliveries.countsFor(notificationId);
        int failed = intValue(counts.getFailed());
        int succeeded = intValue(counts.getSucceeded());
        int total = intValue(counts.getTotal());

        notification.setSuccessfulSends(succeeded);
        notification.setFailedSends(failed);
        notification.setTotalRecipients(recipients);
        notification.setStatus(notification.resolveTerminalStatus());
        notification.setSentAt(LocalDateTime.now());
        notifications.save(notification);

        return new NotificationSender.SendReport(
                notificationId, recipients, total, succeeded, failed, notification.getStatus());
    }

    private static int intValue(Long value) {
        return value == null ? 0 : value.intValue();
    }
}
