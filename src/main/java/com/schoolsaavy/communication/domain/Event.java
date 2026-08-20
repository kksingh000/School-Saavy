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

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;

/**
 * {@code events} — a school calendar entry.
 *
 * <p>Not to be confused with the domain events raised elsewhere in this codebase
 * ({@code FeeEvents}, {@code AttendanceEvents}); those are in-process signals,
 * while this is a persisted, user-visible calendar record.
 */
@Entity
@Table(name = "events")
public class Event extends SoftDeletableEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "school_id", nullable = false)
    private School school;

    /** {@code ON DELETE CASCADE} — deleting the author deletes their events. */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "created_by", nullable = false)
    private User createdBy;

    @Column(name = "title", nullable = false)
    private String title;

    @Column(name = "description", columnDefinition = "TEXT")
    private String description;

    @Convert(converter = EventType.EventTypeConverter.class)
    @Column(name = "type", nullable = false)
    private EventType type;

    @Convert(converter = EventPriority.EventPriorityConverter.class)
    @Column(name = "priority", nullable = false)
    private EventPriority priority = EventPriority.MEDIUM;

    @Column(name = "event_date", nullable = false)
    private LocalDate eventDate;

    @Column(name = "start_time")
    private LocalTime startTime;

    @Column(name = "end_time")
    private LocalTime endTime;

    @Column(name = "location")
    private String location;

    /** Free-form audience tags, e.g. {@code ["parents","teachers"]}. */
    @org.hibernate.annotations.Type(JsonType.class)
    @Column(name = "target_audience", columnDefinition = "json")
    private List<String> targetAudience;

    @org.hibernate.annotations.Type(JsonType.class)
    @Column(name = "affected_classes", columnDefinition = "json")
    private List<Long> affectedClasses;

    @Column(name = "is_recurring", nullable = false)
    private boolean recurring;

    @Convert(converter = RecurrenceType.RecurrenceTypeConverter.class)
    @Column(name = "recurrence_type")
    private RecurrenceType recurrenceType;

    @Column(name = "recurrence_end_date")
    private LocalDate recurrenceEndDate;

    @Column(name = "requires_acknowledgment", nullable = false)
    private boolean requiresAcknowledgment;

    /** Defaults to {@code true}: an event is visible unless explicitly withheld. */
    @Column(name = "is_published", nullable = false)
    private boolean published = true;

    @Column(name = "published_at")
    private LocalDateTime publishedAt;

    @org.hibernate.annotations.Type(JsonType.class)
    @Column(name = "attachments", columnDefinition = "json")
    private List<String> attachments;

    public Event() {
    }

    // --- recurrence ----------------------------------------------------------

    /**
     * The dates a recurring event repeats on, excluding its own.
     *
     * <p>Ports {@code Event::generateRecurringEvents()}. The source builds whole
     * event payloads; this returns only the dates, because the copying of every
     * other field is the caller's concern and mixing the two made the original
     * hard to follow.
     *
     * <p>Returns empty unless all three of {@code is_recurring},
     * {@code recurrence_type} and {@code recurrence_end_date} are set — the same
     * guard the source opens with.
     *
     * @param limit maximum occurrences to generate; see A30. The source has no
     *              limit at all, so callers pass the cap they are willing to write.
     */
    public List<LocalDate> recurrenceDates(int limit) {
        List<LocalDate> dates = new ArrayList<>();
        if (!recurring || recurrenceType == null || recurrenceEndDate == null) {
            return dates;
        }

        LocalDate current = eventDate;
        while (!current.isAfter(recurrenceEndDate) && dates.size() < limit) {
            // The original date is the event itself, not an extra occurrence.
            if (!current.equals(eventDate)) {
                dates.add(current);
            }
            current = advance(current);
        }
        return dates;
    }

    private LocalDate advance(LocalDate from) {
        return switch (recurrenceType) {
            case DAILY -> from.plusDays(1);
            case WEEKLY -> from.plusWeeks(1);
            // plusMonths/plusYears clamp to the last valid day, so a 31st monthly
            // series lands on the 30th in November rather than overflowing into
            // December — the same behaviour Carbon's addMonth() gives.
            case MONTHLY -> from.plusMonths(1);
            case YEARLY -> from.plusYears(1);
        };
    }

    /** Whether the event is visible to non-authors right now. */
    public boolean isVisible() {
        return published && !isDeleted();
    }

    // --- accessors -----------------------------------------------------------

    public School getSchool() { return school; }

    public void setSchool(School school) { this.school = school; }

    public User getCreatedBy() { return createdBy; }

    public void setCreatedBy(User createdBy) { this.createdBy = createdBy; }

    public String getTitle() { return title; }

    public void setTitle(String title) { this.title = title; }

    public String getDescription() { return description; }

    public void setDescription(String description) { this.description = description; }

    public EventType getType() { return type; }

    public void setType(EventType type) { this.type = type; }

    public EventPriority getPriority() { return priority; }

    public void setPriority(EventPriority priority) { this.priority = priority; }

    public LocalDate getEventDate() { return eventDate; }

    public void setEventDate(LocalDate eventDate) { this.eventDate = eventDate; }

    public LocalTime getStartTime() { return startTime; }

    public void setStartTime(LocalTime startTime) { this.startTime = startTime; }

    public LocalTime getEndTime() { return endTime; }

    public void setEndTime(LocalTime endTime) { this.endTime = endTime; }

    public String getLocation() { return location; }

    public void setLocation(String location) { this.location = location; }

    public List<String> getTargetAudience() { return targetAudience; }

    public void setTargetAudience(List<String> targetAudience) { this.targetAudience = targetAudience; }

    public List<Long> getAffectedClasses() { return affectedClasses; }

    public void setAffectedClasses(List<Long> affectedClasses) { this.affectedClasses = affectedClasses; }

    public boolean isRecurring() { return recurring; }

    public void setRecurring(boolean recurring) { this.recurring = recurring; }

    public RecurrenceType getRecurrenceType() { return recurrenceType; }

    public void setRecurrenceType(RecurrenceType recurrenceType) { this.recurrenceType = recurrenceType; }

    public LocalDate getRecurrenceEndDate() { return recurrenceEndDate; }

    public void setRecurrenceEndDate(LocalDate recurrenceEndDate) {
        this.recurrenceEndDate = recurrenceEndDate;
    }

    public boolean isRequiresAcknowledgment() { return requiresAcknowledgment; }

    public void setRequiresAcknowledgment(boolean requiresAcknowledgment) {
        this.requiresAcknowledgment = requiresAcknowledgment;
    }

    public boolean isPublished() { return published; }

    public void setPublished(boolean published) { this.published = published; }

    public LocalDateTime getPublishedAt() { return publishedAt; }

    public void setPublishedAt(LocalDateTime publishedAt) { this.publishedAt = publishedAt; }

    public List<String> getAttachments() { return attachments; }

    public void setAttachments(List<String> attachments) { this.attachments = attachments; }
}
