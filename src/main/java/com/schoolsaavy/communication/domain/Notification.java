package com.schoolsaavy.communication.domain;

import com.schoolsaavy.common.persistence.SoftDeletableEntity;
import com.schoolsaavy.identity.domain.School;
import com.schoolsaavy.identity.domain.User;
import io.hypersistence.utils.hibernate.type.json.JsonType;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * {@code notifications} — one row per send, not per recipient.
 *
 * <p>The per-recipient rows live in {@link NotificationDelivery}; the counters
 * here ({@code total_recipients}, {@code successful_sends}, {@code failed_sends})
 * are denormalised roll-ups the source maintains as deliveries resolve.
 *
 * <p>Three JSON columns hold the audience, and which one is populated depends on
 * {@code target_type} — see {@link NotificationTarget}. They are mapped as typed
 * collections rather than raw strings so a malformed audience fails on write
 * rather than at send time.
 */
@Entity
@Table(name = "notifications")
public class Notification extends SoftDeletableEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "school_id", nullable = false)
    private School school;

    @Convert(converter = NotificationType.NotificationTypeConverter.class)
    @Column(name = "type", nullable = false)
    private NotificationType type = NotificationType.GENERAL;

    @Convert(converter = NotificationPriority.NotificationPriorityConverter.class)
    @Column(name = "priority", nullable = false)
    private NotificationPriority priority = NotificationPriority.NORMAL;

    @Column(name = "title", nullable = false)
    private String title;

    @Column(name = "message", nullable = false, columnDefinition = "TEXT")
    private String message;

    /** Free-form payload forwarded to the device in the FCM data block. */
    @org.hibernate.annotations.Type(JsonType.class)
    @Column(name = "data", columnDefinition = "json")
    private Map<String, Object> data;

    /**
     * Who sent it. Nullable, and {@code ON DELETE SET NULL} — a notification
     * outlives the admin who sent it.
     */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "sender_id")
    private User sender;

    @Column(name = "sender_type")
    private String senderType;

    @Convert(converter = NotificationTarget.NotificationTargetConverter.class)
    @Column(name = "target_type", nullable = false)
    private NotificationTarget targetType;

    @org.hibernate.annotations.Type(JsonType.class)
    @Column(name = "target_ids", columnDefinition = "json")
    private List<Long> targetIds;

    @org.hibernate.annotations.Type(JsonType.class)
    @Column(name = "target_classes", columnDefinition = "json")
    private List<Long> targetClasses;

    /**
     * Present in the schema but unused by any code path in the source — target
     * selection is by grade nowhere. Mapped so the column round-trips rather than
     * being silently dropped on update.
     */
    @org.hibernate.annotations.Type(JsonType.class)
    @Column(name = "target_grades", columnDefinition = "json")
    private List<Long> targetGrades;

    /**
     * The FCM tokens the send actually used, snapshotted at send time.
     *
     * <p>Kept because a device can rotate or lose its token afterwards; without
     * the snapshot there is no way to tell which device a failure belonged to.
     */
    @org.hibernate.annotations.Type(JsonType.class)
    @Column(name = "firebase_tokens", columnDefinition = "json")
    private List<String> firebaseTokens;

    @Column(name = "firebase_message_id")
    private String firebaseMessageId;

    @org.hibernate.annotations.Type(JsonType.class)
    @Column(name = "firebase_response", columnDefinition = "json")
    private Map<String, Object> firebaseResponse;

    @Convert(converter = NotificationStatus.NotificationStatusConverter.class)
    @Column(name = "status", nullable = false)
    private NotificationStatus status = NotificationStatus.PENDING;

    @Column(name = "total_recipients", nullable = false)
    private int totalRecipients;

    @Column(name = "successful_sends", nullable = false)
    private int successfulSends;

    @Column(name = "failed_sends", nullable = false)
    private int failedSends;

    @Column(name = "scheduled_at")
    private LocalDateTime scheduledAt;

    @Column(name = "sent_at")
    private LocalDateTime sentAt;

    @Column(name = "expires_at")
    private LocalDateTime expiresAt;

    /**
     * Set independently of {@code priority} in the source, and the two can
     * disagree. Preserved rather than derived, because deriving it would change
     * how existing rows behave.
     */
    @Column(name = "is_urgent", nullable = false)
    private boolean urgent;

    @Column(name = "requires_acknowledgment", nullable = false)
    private boolean requiresAcknowledgment;

    @Column(name = "is_broadcast", nullable = false)
    private boolean broadcast;

    @Column(name = "image_url")
    private String imageUrl;

    @Column(name = "action_url")
    private String actionUrl;

    public Notification() {
    }

    // --- behaviour -----------------------------------------------------------

    /**
     * Resolves the terminal status from the delivery counters.
     *
     * <p>{@code partial} when some succeeded and some failed; {@code failed} when
     * none succeeded but attempts were made; {@code sent} otherwise. A send with
     * no recipients at all counts as {@code sent} — there was nothing to fail.
     */
    public NotificationStatus resolveTerminalStatus() {
        if (failedSends > 0 && successfulSends > 0) {
            return NotificationStatus.PARTIAL;
        }
        if (failedSends > 0) {
            return NotificationStatus.FAILED;
        }
        return NotificationStatus.SENT;
    }

    /** Whether a scheduled notification's time has arrived. */
    public boolean isDueForDispatch(LocalDateTime now) {
        return status.isAwaitingDispatch()
                && scheduledAt != null
                && !scheduledAt.isAfter(now);
    }

    /** Whether the notification has passed its expiry, if it has one. */
    public boolean isExpired(LocalDateTime now) {
        return expiresAt != null && expiresAt.isBefore(now);
    }

    // --- accessors -----------------------------------------------------------

    public School getSchool() { return school; }

    public void setSchool(School school) { this.school = school; }

    public NotificationType getType() { return type; }

    public void setType(NotificationType type) { this.type = type; }

    public NotificationPriority getPriority() { return priority; }

    public void setPriority(NotificationPriority priority) { this.priority = priority; }

    public String getTitle() { return title; }

    public void setTitle(String title) { this.title = title; }

    public String getMessage() { return message; }

    public void setMessage(String message) { this.message = message; }

    public Map<String, Object> getData() { return data; }

    public void setData(Map<String, Object> data) { this.data = data; }

    public User getSender() { return sender; }

    public void setSender(User sender) { this.sender = sender; }

    public String getSenderType() { return senderType; }

    public void setSenderType(String senderType) { this.senderType = senderType; }

    public NotificationTarget getTargetType() { return targetType; }

    public void setTargetType(NotificationTarget targetType) { this.targetType = targetType; }

    public List<Long> getTargetIds() { return targetIds; }

    public void setTargetIds(List<Long> targetIds) { this.targetIds = targetIds; }

    public List<Long> getTargetClasses() { return targetClasses; }

    public void setTargetClasses(List<Long> targetClasses) { this.targetClasses = targetClasses; }

    public List<Long> getTargetGrades() { return targetGrades; }

    public void setTargetGrades(List<Long> targetGrades) { this.targetGrades = targetGrades; }

    public List<String> getFirebaseTokens() { return firebaseTokens; }

    public void setFirebaseTokens(List<String> firebaseTokens) { this.firebaseTokens = firebaseTokens; }

    public String getFirebaseMessageId() { return firebaseMessageId; }

    public void setFirebaseMessageId(String firebaseMessageId) { this.firebaseMessageId = firebaseMessageId; }

    public Map<String, Object> getFirebaseResponse() { return firebaseResponse; }

    public void setFirebaseResponse(Map<String, Object> firebaseResponse) {
        this.firebaseResponse = firebaseResponse;
    }

    public NotificationStatus getStatus() { return status; }

    public void setStatus(NotificationStatus status) { this.status = status; }

    public int getTotalRecipients() { return totalRecipients; }

    public void setTotalRecipients(int totalRecipients) { this.totalRecipients = totalRecipients; }

    public int getSuccessfulSends() { return successfulSends; }

    public void setSuccessfulSends(int successfulSends) { this.successfulSends = successfulSends; }

    public int getFailedSends() { return failedSends; }

    public void setFailedSends(int failedSends) { this.failedSends = failedSends; }

    public LocalDateTime getScheduledAt() { return scheduledAt; }

    public void setScheduledAt(LocalDateTime scheduledAt) { this.scheduledAt = scheduledAt; }

    public LocalDateTime getSentAt() { return sentAt; }

    public void setSentAt(LocalDateTime sentAt) { this.sentAt = sentAt; }

    public LocalDateTime getExpiresAt() { return expiresAt; }

    public void setExpiresAt(LocalDateTime expiresAt) { this.expiresAt = expiresAt; }

    public boolean isUrgent() { return urgent; }

    public void setUrgent(boolean urgent) { this.urgent = urgent; }

    public boolean isRequiresAcknowledgment() { return requiresAcknowledgment; }

    public void setRequiresAcknowledgment(boolean requiresAcknowledgment) {
        this.requiresAcknowledgment = requiresAcknowledgment;
    }

    public boolean isBroadcast() { return broadcast; }

    public void setBroadcast(boolean broadcast) { this.broadcast = broadcast; }

    public String getImageUrl() { return imageUrl; }

    public void setImageUrl(String imageUrl) { this.imageUrl = imageUrl; }

    public String getActionUrl() { return actionUrl; }

    public void setActionUrl(String actionUrl) { this.actionUrl = actionUrl; }
}
