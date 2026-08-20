package com.schoolsaavy.communication.domain;

import com.schoolsaavy.common.persistence.BaseEntity;
import com.schoolsaavy.identity.domain.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.time.LocalDateTime;

/**
 * {@code event_acknowledgments} — a user confirming they have seen an event.
 *
 * <p>Unique on {@code (event_id, user_id)}: one acknowledgment per person per
 * event. A second attempt updates the existing row rather than inserting.
 *
 * <p>{@code acknowledged_at} is {@code NOT NULL} — unlike the notification
 * delivery's nullable equivalent, a row here exists only because someone
 * acknowledged, so the timestamp is always known.
 */
@Entity
@Table(name = "event_acknowledgments")
public class EventAcknowledgment extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "event_id", nullable = false)
    private Event event;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(name = "acknowledged_at", nullable = false)
    private LocalDateTime acknowledgedAt;

    @Column(name = "comments", columnDefinition = "TEXT")
    private String comments;

    public EventAcknowledgment() {
    }

    public EventAcknowledgment(Event event, User user, String comments) {
        this.event = event;
        this.user = user;
        this.comments = comments;
        this.acknowledgedAt = LocalDateTime.now();
    }

    public Event getEvent() { return event; }

    public void setEvent(Event event) { this.event = event; }

    public User getUser() { return user; }

    public void setUser(User user) { this.user = user; }

    public LocalDateTime getAcknowledgedAt() { return acknowledgedAt; }

    public void setAcknowledgedAt(LocalDateTime acknowledgedAt) { this.acknowledgedAt = acknowledgedAt; }

    public String getComments() { return comments; }

    public void setComments(String comments) { this.comments = comments; }
}
