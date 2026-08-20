package com.schoolsaavy.communication.domain;

import com.schoolsaavy.common.persistence.SoftDeletableEntity;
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
import java.util.Map;

/**
 * {@code notification_deliveries} — one row per recipient per notification.
 *
 * <p>This is what a parent's app reads: their notification list is a join over
 * their own delivery rows, not over {@link Notification} directly.
 *
 * <p>Carries no {@code school_id} of its own; tenancy is inherited through the
 * notification. Queries that filter by school must therefore join, which the
 * repository does explicitly rather than relying on the recipient's own school.
 */
@Entity
@Table(name = "notification_deliveries")
public class NotificationDelivery extends SoftDeletableEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "notification_id", nullable = false)
    private Notification notification;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    /**
     * The device token this delivery targeted.
     *
     * <p>A user with several registered devices gets several delivery rows for one
     * notification — one per token.
     */
    @Column(name = "firebase_token")
    private String firebaseToken;

    @Convert(converter = DeliveryStatus.DeliveryStatusConverter.class)
    @Column(name = "status", nullable = false)
    private DeliveryStatus status = DeliveryStatus.PENDING;

    @Column(name = "error_message", columnDefinition = "TEXT")
    private String errorMessage;

    @Column(name = "retry_count", nullable = false)
    private int retryCount;

    @Column(name = "last_retry_at")
    private LocalDateTime lastRetryAt;

    @org.hibernate.annotations.Type(JsonType.class)
    @Column(name = "firebase_response", columnDefinition = "json")
    private Map<String, Object> firebaseResponse;

    @Column(name = "sent_at")
    private LocalDateTime sentAt;

    @Column(name = "delivered_at")
    private LocalDateTime deliveredAt;

    @Column(name = "read_at")
    private LocalDateTime readAt;

    @Column(name = "acknowledged_at")
    private LocalDateTime acknowledgedAt;

    public NotificationDelivery() {
    }

    public NotificationDelivery(Notification notification, User user, String firebaseToken) {
        this.notification = notification;
        this.user = user;
        this.firebaseToken = firebaseToken;
    }

    // --- transitions ---------------------------------------------------------

    /** Records a successful hand-off to Firebase. */
    public void markSent(Map<String, Object> response) {
        this.status = DeliveryStatus.SENT;
        this.sentAt = LocalDateTime.now();
        this.firebaseResponse = response;
        this.errorMessage = null;
    }

    /** Records a failed hand-off, keeping the reason for the retry path. */
    public void markFailed(String error, Map<String, Object> response) {
        this.status = DeliveryStatus.FAILED;
        this.errorMessage = error;
        this.firebaseResponse = response;
    }

    /**
     * Marks the notification read by its recipient.
     *
     * <p>Idempotent, and never walks the status backwards: a delivery already
     * acknowledged stays acknowledged, since acknowledgment implies reading.
     */
    public void markRead() {
        if (readAt == null) {
            this.readAt = LocalDateTime.now();
        }
        if (status != DeliveryStatus.ACKNOWLEDGED) {
            this.status = DeliveryStatus.READ;
        }
    }

    /**
     * Marks the notification acknowledged.
     *
     * <p>Also stamps {@code read_at} when it is not already set — acknowledging
     * something without having read it is not a state worth representing.
     */
    public void markAcknowledged() {
        if (readAt == null) {
            this.readAt = LocalDateTime.now();
        }
        if (acknowledgedAt == null) {
            this.acknowledgedAt = LocalDateTime.now();
        }
        this.status = DeliveryStatus.ACKNOWLEDGED;
    }

    /** Records a retry attempt. Callers then re-send and mark the outcome. */
    public void recordRetry() {
        this.retryCount++;
        this.lastRetryAt = LocalDateTime.now();
    }

    public boolean isUnread() {
        return readAt == null;
    }

    // --- accessors -----------------------------------------------------------

    public Notification getNotification() { return notification; }

    public void setNotification(Notification notification) { this.notification = notification; }

    public User getUser() { return user; }

    public void setUser(User user) { this.user = user; }

    public String getFirebaseToken() { return firebaseToken; }

    public void setFirebaseToken(String firebaseToken) { this.firebaseToken = firebaseToken; }

    public DeliveryStatus getStatus() { return status; }

    public void setStatus(DeliveryStatus status) { this.status = status; }

    public String getErrorMessage() { return errorMessage; }

    public void setErrorMessage(String errorMessage) { this.errorMessage = errorMessage; }

    public int getRetryCount() { return retryCount; }

    public void setRetryCount(int retryCount) { this.retryCount = retryCount; }

    public LocalDateTime getLastRetryAt() { return lastRetryAt; }

    public void setLastRetryAt(LocalDateTime lastRetryAt) { this.lastRetryAt = lastRetryAt; }

    public Map<String, Object> getFirebaseResponse() { return firebaseResponse; }

    public void setFirebaseResponse(Map<String, Object> firebaseResponse) {
        this.firebaseResponse = firebaseResponse;
    }

    public LocalDateTime getSentAt() { return sentAt; }

    public void setSentAt(LocalDateTime sentAt) { this.sentAt = sentAt; }

    public LocalDateTime getDeliveredAt() { return deliveredAt; }

    public void setDeliveredAt(LocalDateTime deliveredAt) { this.deliveredAt = deliveredAt; }

    public LocalDateTime getReadAt() { return readAt; }

    public void setReadAt(LocalDateTime readAt) { this.readAt = readAt; }

    public LocalDateTime getAcknowledgedAt() { return acknowledgedAt; }

    public void setAcknowledgedAt(LocalDateTime acknowledgedAt) { this.acknowledgedAt = acknowledgedAt; }
}
