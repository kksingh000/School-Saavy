package com.schoolsaavy.communication.service;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.schoolsaavy.common.exception.ApiExceptions;
import com.schoolsaavy.common.tenancy.TenantContext;
import com.schoolsaavy.communication.domain.Notification;
import com.schoolsaavy.communication.domain.NotificationDelivery;
import com.schoolsaavy.communication.domain.NotificationPriority;
import com.schoolsaavy.communication.domain.NotificationStatus;
import com.schoolsaavy.communication.domain.NotificationTarget;
import com.schoolsaavy.communication.domain.NotificationType;
import com.schoolsaavy.communication.repository.NotificationDeliveryRepository;
import com.schoolsaavy.communication.repository.NotificationRepository;
import com.schoolsaavy.identity.domain.School;
import com.schoolsaavy.identity.domain.User;
import com.schoolsaavy.identity.repository.SchoolRepository;
import com.schoolsaavy.identity.repository.UserRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Creating, listing and dispatching notifications.
 *
 * <p>The counterpart of {@code App\Services\NotificationService}, minus the send
 * mechanics — those live in {@link NotificationSender}, and the audience rules in
 * {@link NotificationAudienceResolver}. This class owns the API-facing shape:
 * what a notification looks like to an admin, and what happens when one is sent
 * or scheduled.
 */
@Service
public class NotificationService {

    private final NotificationRepository notifications;
    private final NotificationDeliveryRepository deliveries;
    private final NotificationSender sender;
    private final SchoolRepository schools;
    private final UserRepository users;

    public NotificationService(NotificationRepository notifications,
                               NotificationDeliveryRepository deliveries,
                               NotificationSender sender,
                               SchoolRepository schools,
                               UserRepository users) {
        this.notifications = notifications;
        this.deliveries = deliveries;
        this.sender = sender;
        this.schools = schools;
        this.users = users;
    }

    // --- response shapes -----------------------------------------------------

    @JsonInclude(JsonInclude.Include.ALWAYS)
    @JsonPropertyOrder({"id", "school_id", "type", "priority", "title", "message", "data",
            "sender_id", "sender_name", "target_type", "target_ids", "target_classes",
            "status", "total_recipients", "successful_sends", "failed_sends",
            "scheduled_at", "sent_at", "expires_at", "is_urgent",
            "requires_acknowledgment", "is_broadcast", "image_url", "action_url",
            "created_at", "updated_at"})
    public record NotificationResponse(
            @JsonProperty("id") Long id,
            @JsonProperty("school_id") Long schoolId,
            @JsonProperty("type") String type,
            @JsonProperty("priority") String priority,
            @JsonProperty("title") String title,
            @JsonProperty("message") String message,
            @JsonProperty("data") Map<String, Object> data,
            @JsonProperty("sender_id") Long senderId,
            @JsonProperty("sender_name") String senderName,
            @JsonProperty("target_type") String targetType,
            @JsonProperty("target_ids") List<Long> targetIds,
            @JsonProperty("target_classes") List<Long> targetClasses,
            @JsonProperty("status") String status,
            @JsonProperty("total_recipients") int totalRecipients,
            @JsonProperty("successful_sends") int successfulSends,
            @JsonProperty("failed_sends") int failedSends,
            @JsonProperty("scheduled_at") LocalDateTime scheduledAt,
            @JsonProperty("sent_at") LocalDateTime sentAt,
            @JsonProperty("expires_at") LocalDateTime expiresAt,
            @JsonProperty("is_urgent") boolean urgent,
            @JsonProperty("requires_acknowledgment") boolean requiresAcknowledgment,
            @JsonProperty("is_broadcast") boolean broadcast,
            @JsonProperty("image_url") String imageUrl,
            @JsonProperty("action_url") String actionUrl,
            @JsonProperty("created_at") Instant createdAt,
            @JsonProperty("updated_at") Instant updatedAt
    ) {}

    @JsonPropertyOrder({"id", "user_id", "user_name", "user_email", "status",
            "error_message", "retry_count", "sent_at", "delivered_at",
            "read_at", "acknowledged_at"})
    public record DeliveryResponse(
            @JsonProperty("id") Long id,
            @JsonProperty("user_id") Long userId,
            @JsonProperty("user_name") String userName,
            @JsonProperty("user_email") String userEmail,
            @JsonProperty("status") String status,
            @JsonProperty("error_message") String errorMessage,
            @JsonProperty("retry_count") int retryCount,
            @JsonProperty("sent_at") LocalDateTime sentAt,
            @JsonProperty("delivered_at") LocalDateTime deliveredAt,
            @JsonProperty("read_at") LocalDateTime readAt,
            @JsonProperty("acknowledged_at") LocalDateTime acknowledgedAt
    ) {}

    /** A notification as its recipient sees it — their delivery, plus the content. */
    @JsonPropertyOrder({"id", "notification_id", "type", "priority", "title", "message",
            "data", "image_url", "action_url", "requires_acknowledgment",
            "status", "read_at", "acknowledged_at", "created_at"})
    public record InboxResponse(
            @JsonProperty("id") Long id,
            @JsonProperty("notification_id") Long notificationId,
            @JsonProperty("type") String type,
            @JsonProperty("priority") String priority,
            @JsonProperty("title") String title,
            @JsonProperty("message") String message,
            @JsonProperty("data") Map<String, Object> data,
            @JsonProperty("image_url") String imageUrl,
            @JsonProperty("action_url") String actionUrl,
            @JsonProperty("requires_acknowledgment") boolean requiresAcknowledgment,
            @JsonProperty("status") String status,
            @JsonProperty("read_at") LocalDateTime readAt,
            @JsonProperty("acknowledged_at") LocalDateTime acknowledgedAt,
            @JsonProperty("created_at") Instant createdAt
    ) {}

    public record SendInput(
            String type, String priority, String title, String message,
            Map<String, Object> data, String targetType,
            List<Long> targetIds, List<Long> targetClasses,
            LocalDateTime scheduledAt, LocalDateTime expiresAt,
            Boolean urgent, Boolean requiresAcknowledgment, Boolean broadcast,
            String imageUrl, String actionUrl
    ) {}

    // --- creating and sending ------------------------------------------------

    /**
     * Creates a notification and either sends it now or leaves it scheduled.
     *
     * <p>The source branches on {@code scheduled_at} being present. Preserved: a
     * notification with a future timestamp is stored {@code scheduled} and picked
     * up by {@link NotificationDispatchScheduler}.
     *
     * <p>A {@code scheduled_at} in the <em>past</em> sends immediately rather than
     * waiting for the next sweep, which is what a caller passing one means.
     */
    @Transactional
    public NotificationResponse createAndSend(SendInput input, Long senderUserId) {
        Notification notification = persist(input, senderUserId);

        boolean scheduledForLater = notification.getScheduledAt() != null
                && notification.getScheduledAt().isAfter(LocalDateTime.now());

        if (scheduledForLater) {
            notification.setStatus(NotificationStatus.SCHEDULED);
            return toResponse(notifications.save(notification));
        }

        sender.send(notification);
        return get(notification.getId());
    }

    private Notification persist(SendInput input, Long senderUserId) {
        Long schoolId = TenantContext.requireSchoolId();
        School school = schools.findById(schoolId)
                .orElseThrow(() -> new ApiExceptions.ResourceNotFound("School not found"));

        NotificationTarget target = NotificationTarget.fromValue(input.targetType());

        // Validated here rather than in the resolver: refusing at the edge tells
        // the caller what is wrong, where the resolver can only log and send to
        // nobody.
        if (target.requiresUserIds() && isEmpty(input.targetIds())) {
            throw ApiExceptions.Validation.of("target_ids",
                    "The target ids field is required when target type is " + target.getValue() + ".");
        }
        if (target.requiresClassIds() && isEmpty(input.targetClasses())) {
            throw ApiExceptions.Validation.of("target_classes",
                    "The target classes field is required when target type is " + target.getValue() + ".");
        }

        Notification notification = new Notification();
        notification.setSchool(school);
        notification.setType(NotificationType.fromValue(input.type()));
        notification.setPriority(NotificationPriority.fromValue(input.priority()));
        notification.setTitle(input.title());
        notification.setMessage(input.message());
        notification.setData(input.data());
        notification.setTargetType(target);
        notification.setTargetIds(input.targetIds());
        notification.setTargetClasses(input.targetClasses());
        notification.setScheduledAt(input.scheduledAt());
        notification.setExpiresAt(input.expiresAt());
        notification.setUrgent(Boolean.TRUE.equals(input.urgent()));
        notification.setRequiresAcknowledgment(Boolean.TRUE.equals(input.requiresAcknowledgment()));
        notification.setBroadcast(Boolean.TRUE.equals(input.broadcast()));
        notification.setImageUrl(input.imageUrl());
        notification.setActionUrl(input.actionUrl());
        notification.setStatus(NotificationStatus.PENDING);

        if (senderUserId != null) {
            users.findById(senderUserId).ifPresent(notification::setSender);
            notification.setSenderType("App\\Models\\User");
        }

        return notifications.save(notification);
    }

    /**
     * Re-sends the failed deliveries of a notification.
     *
     * <p>Refuses anything not actually failed, matching the source's
     * {@code status !== STATUS_FAILED} guard — but widened to {@code partial} as
     * well, since a partial send is precisely the case with failures worth
     * retrying. The source's own check rejects {@code partial}, so its retry
     * endpoint cannot fix the most common failure mode (A36).
     */
    @Transactional
    public NotificationResponse retry(Long id) {
        Notification notification = load(id);

        if (!notification.getStatus().isRetryable()) {
            throw new ApiExceptions.BusinessRule("Only failed notifications can be retried");
        }

        sender.retryFailed(notification);
        return get(id);
    }

    // --- reading -------------------------------------------------------------

    @Transactional(readOnly = true)
    public Page<NotificationResponse> list(String type, String status,
                                           Instant from, Instant to,
                                           int page, int perPage) {
        Long schoolId = TenantContext.requireSchoolId();

        return notifications.search(
                        schoolId,
                        type == null ? null : NotificationType.fromValue(type),
                        status == null ? null : NotificationStatus.fromValue(status),
                        from, to,
                        PageRequest.of(page, perPage))
                .map(NotificationService::toResponse);
    }

    @Transactional(readOnly = true)
    public NotificationResponse get(Long id) {
        return toResponse(load(id));
    }

    @Transactional(readOnly = true)
    public List<DeliveryResponse> deliveriesFor(Long id) {
        load(id);   // tenant check
        return deliveries.findByNotificationIdOrderByCreatedAtDesc(id).stream()
                .map(NotificationService::toDeliveryResponse)
                .toList();
    }

    @Transactional
    public void delete(Long id) {
        Notification notification = load(id);
        notification.setDeletedAt(Instant.now());
        notifications.save(notification);
    }

    /** Aggregate counts for the stats endpoint. */
    @Transactional(readOnly = true)
    public Map<String, Object> stats(Instant from, Instant to) {
        Long schoolId = TenantContext.requireSchoolId();

        // Every status is present with an explicit zero — a client charting these
        // should not have to guess whether a missing key means zero or unknown.
        Map<NotificationStatus, Long> byStatus = new EnumMap<>(NotificationStatus.class);
        for (NotificationStatus status : NotificationStatus.values()) {
            byStatus.put(status, 0L);
        }
        notifications.countByStatus(schoolId, from, to)
                .forEach(row -> byStatus.put(row.getStatus(), row.getTotal()));

        Map<String, Object> statusCounts = new LinkedHashMap<>();
        byStatus.forEach((status, count) -> statusCounts.put(status.getValue(), count));

        var totals = notifications.deliveryTotals(schoolId, from, to);
        long recipients = orZero(totals.getRecipients());
        long successful = orZero(totals.getSuccessful());
        long failed = orZero(totals.getFailed());

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("total_notifications", byStatus.values().stream().mapToLong(Long::longValue).sum());
        payload.put("by_status", statusCounts);
        payload.put("total_recipients", recipients);
        payload.put("successful_sends", successful);
        payload.put("failed_sends", failed);
        payload.put("delivery_rate", deliveryRate(successful, successful + failed));
        return payload;
    }

    /**
     * Successful sends as a percentage of attempts, to two decimal places.
     *
     * <p>Zero attempts yields {@code 0.0}, not a division by zero — a school that
     * has sent nothing has not failed at anything.
     */
    private static double deliveryRate(long successful, long attempted) {
        if (attempted == 0) {
            return 0.0;
        }
        return Math.round((successful * 10000.0) / attempted) / 100.0;
    }

    // --- recipient-facing ----------------------------------------------------

    @Transactional(readOnly = true)
    public Page<InboxResponse> inbox(Long userId, boolean unreadOnly, int page, int perPage) {
        return deliveries.findForUser(userId, unreadOnly, PageRequest.of(page, perPage))
                .map(NotificationService::toInboxResponse);
    }

    @Transactional(readOnly = true)
    public long unreadCount(Long userId) {
        return deliveries.countByUserIdAndReadAtIsNull(userId);
    }

    @Transactional
    public InboxResponse markRead(Long userId, Long notificationId) {
        NotificationDelivery delivery = requireDelivery(userId, notificationId);
        delivery.markRead();
        return toInboxResponse(deliveries.save(delivery));
    }

    @Transactional
    public InboxResponse markAcknowledged(Long userId, Long notificationId) {
        NotificationDelivery delivery = requireDelivery(userId, notificationId);
        delivery.markAcknowledged();
        return toInboxResponse(deliveries.save(delivery));
    }

    /**
     * Marks everything in a user's inbox read.
     *
     * @return how many were changed
     */
    @Transactional
    public int markAllRead(Long userId) {
        var unread = deliveries.findForUser(userId, true, PageRequest.of(0, Integer.MAX_VALUE));
        unread.forEach(NotificationDelivery::markRead);
        deliveries.saveAll(unread.getContent());
        return (int) unread.getTotalElements();
    }

    // --- helpers -------------------------------------------------------------

    private Notification load(Long id) {
        Long schoolId = TenantContext.requireSchoolId();
        return notifications.findByIdAndSchoolId(id, schoolId)
                .orElseThrow(() -> new ApiExceptions.ResourceNotFound(
                        "App\\Models\\Notification", id));
    }

    private NotificationDelivery requireDelivery(Long userId, Long notificationId) {
        return deliveries.findForUserAndNotification(notificationId, userId)
                .orElseThrow(() -> new ApiExceptions.ResourceNotFound(
                        "App\\Models\\NotificationDelivery", notificationId));
    }

    private static boolean isEmpty(List<Long> ids) {
        return ids == null || ids.isEmpty();
    }

    private static long orZero(Long value) {
        return value == null ? 0L : value;
    }

    private static NotificationResponse toResponse(Notification n) {
        User sender = n.getSender();
        return new NotificationResponse(
                n.getId(), n.getSchool().getId(),
                n.getType() == null ? null : n.getType().getValue(),
                n.getPriority() == null ? null : n.getPriority().getValue(),
                n.getTitle(), n.getMessage(), n.getData(),
                sender == null ? null : sender.getId(),
                sender == null ? null : sender.getName(),
                n.getTargetType() == null ? null : n.getTargetType().getValue(),
                n.getTargetIds(), n.getTargetClasses(),
                n.getStatus() == null ? null : n.getStatus().getValue(),
                n.getTotalRecipients(), n.getSuccessfulSends(), n.getFailedSends(),
                n.getScheduledAt(), n.getSentAt(), n.getExpiresAt(),
                n.isUrgent(), n.isRequiresAcknowledgment(), n.isBroadcast(),
                n.getImageUrl(), n.getActionUrl(),
                n.getCreatedAt(), n.getUpdatedAt());
    }

    private static DeliveryResponse toDeliveryResponse(NotificationDelivery d) {
        User user = d.getUser();
        return new DeliveryResponse(
                d.getId(), user.getId(), user.getName(), user.getEmail(),
                d.getStatus() == null ? null : d.getStatus().getValue(),
                d.getErrorMessage(), d.getRetryCount(),
                d.getSentAt(), d.getDeliveredAt(), d.getReadAt(), d.getAcknowledgedAt());
    }

    private static InboxResponse toInboxResponse(NotificationDelivery d) {
        Notification n = d.getNotification();
        return new InboxResponse(
                d.getId(), n.getId(),
                n.getType() == null ? null : n.getType().getValue(),
                n.getPriority() == null ? null : n.getPriority().getValue(),
                n.getTitle(), n.getMessage(), n.getData(),
                n.getImageUrl(), n.getActionUrl(), n.isRequiresAcknowledgment(),
                d.getStatus() == null ? null : d.getStatus().getValue(),
                d.getReadAt(), d.getAcknowledgedAt(),
                n.getCreatedAt());
    }
}
