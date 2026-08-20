package com.schoolsaavy.communication.domain;

import com.schoolsaavy.common.persistence.BaseEntity;
import io.hypersistence.utils.hibernate.type.json.JsonType;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.time.LocalDateTime;
import java.util.Map;

/**
 * {@code contact_submissions} — a sales enquiry from the public marketing form.
 *
 * <p><b>Not school-scoped.</b> This is the one table in the application with no
 * {@code school_id}: the submitter has no account and belongs to no tenant yet —
 * they are asking to become one. Every other entity in this codebase carries a
 * tenant; this one deliberately does not, so {@code TenantContext} must not be
 * consulted when reading or writing it.
 *
 * <p>{@code ip_address} is {@code NOT NULL} while {@code user_agent} is nullable,
 * which is the right way round: a request always has a source address, but a
 * scripted client may send no user agent at all.
 */
@Entity
@Table(name = "contact_submissions")
public class ContactSubmission extends BaseEntity {

    @Column(name = "full_name", nullable = false)
    private String fullName;

    @Column(name = "email", nullable = false)
    private String email;

    @Column(name = "school_name", nullable = false)
    private String schoolName;

    @Convert(converter = ContactUserRole.ContactUserRoleConverter.class)
    @Column(name = "user_role", nullable = false)
    private ContactUserRole userRole;

    /**
     * A free-text band such as {@code "100-500"}, not a number — the form offers
     * ranges, and the column is a {@code VARCHAR} to match.
     */
    @Column(name = "total_students")
    private String totalStudents;

    @Column(name = "message", columnDefinition = "TEXT")
    private String message;

    @Column(name = "ip_address", nullable = false)
    private String ipAddress;

    @Column(name = "user_agent")
    private String userAgent;

    @Convert(converter = ContactStatus.ContactStatusConverter.class)
    @Column(name = "status", nullable = false)
    private ContactStatus status = ContactStatus.PENDING;

    @Column(name = "contacted_at")
    private LocalDateTime contactedAt;

    @Column(name = "notes", columnDefinition = "TEXT")
    private String notes;

    /**
     * The advisory bot score — see {@code ContactSecurityScorer}.
     *
     * <p>Recorded for a human triaging the queue. Nothing acts on it; automatic
     * filtering is switched off in the source.
     */
    @org.hibernate.annotations.Type(JsonType.class)
    @Column(name = "spam_score", columnDefinition = "json")
    private Map<String, Object> spamScore;

    public ContactSubmission() {
    }

    /**
     * Moves the enquiry along the pipeline.
     *
     * <p>{@code contacted_at} is stamped only when the new status is exactly
     * {@code contacted}. Moving straight to {@code demo_scheduled} or
     * {@code converted} leaves it null, which looks like an oversight but is what
     * the source does — and the admin list reads the column, so filling it in
     * would change what that list shows for existing workflows.
     *
     * <p>An existing timestamp is never overwritten: it records first contact.
     */
    public void transitionTo(ContactStatus next) {
        if (next == ContactStatus.CONTACTED && contactedAt == null) {
            this.contactedAt = LocalDateTime.now();
        }
        this.status = next;
    }

    public String getFullName() { return fullName; }

    public void setFullName(String fullName) { this.fullName = fullName; }

    public String getEmail() { return email; }

    public void setEmail(String email) { this.email = email; }

    public String getSchoolName() { return schoolName; }

    public void setSchoolName(String schoolName) { this.schoolName = schoolName; }

    public ContactUserRole getUserRole() { return userRole; }

    public void setUserRole(ContactUserRole userRole) { this.userRole = userRole; }

    public String getTotalStudents() { return totalStudents; }

    public void setTotalStudents(String totalStudents) { this.totalStudents = totalStudents; }

    public String getMessage() { return message; }

    public void setMessage(String message) { this.message = message; }

    public String getIpAddress() { return ipAddress; }

    public void setIpAddress(String ipAddress) { this.ipAddress = ipAddress; }

    public String getUserAgent() { return userAgent; }

    public void setUserAgent(String userAgent) { this.userAgent = userAgent; }

    public ContactStatus getStatus() { return status; }

    public void setStatus(ContactStatus status) { this.status = status; }

    public LocalDateTime getContactedAt() { return contactedAt; }

    public void setContactedAt(LocalDateTime contactedAt) { this.contactedAt = contactedAt; }

    public String getNotes() { return notes; }

    public void setNotes(String notes) { this.notes = notes; }

    public Map<String, Object> getSpamScore() { return spamScore; }

    public void setSpamScore(Map<String, Object> spamScore) { this.spamScore = spamScore; }
}
