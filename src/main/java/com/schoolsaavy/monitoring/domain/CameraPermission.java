package com.schoolsaavy.monitoring.domain;

import com.schoolsaavy.common.persistence.SoftDeletableEntity;
import com.schoolsaavy.identity.domain.School;
import com.schoolsaavy.identity.domain.Student;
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
 * {@code camera_permissions} — one parent's approved access to one camera, on
 * behalf of one child.
 *
 * <p>Unique on {@code (camera_id, parent_id, student_id)}. The student is part of
 * the key because a parent with two children in different classrooms needs a
 * separate grant per child, and revoking one must not revoke the other.
 *
 * <h2>Two independent gates</h2>
 * {@code request_status} is the approval workflow — has an admin said yes?
 * {@code access_granted} is the live switch — is it on right now? An admin can
 * suspend access without rejecting the request, so both are checked. The column
 * default for {@code access_granted} is {@code 0}: a newly created request grants
 * nothing until someone approves it.
 */
@Entity
@Table(name = "camera_permissions")
public class CameraPermission extends SoftDeletableEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "school_id", nullable = false)
    private School school;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "camera_id", nullable = false)
    private SchoolCamera camera;

    /** The parent's {@code users} row, not their {@code parents} profile. */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "parent_id", nullable = false)
    private User parent;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "student_id", nullable = false)
    private Student student;

    @Column(name = "access_granted", nullable = false)
    private boolean accessGranted;

    @Column(name = "access_start_time")
    private LocalDateTime accessStartTime;

    @Column(name = "access_end_time")
    private LocalDateTime accessEndTime;

    @Convert(converter = PermissionType.PermissionTypeConverter.class)
    @Column(name = "permission_type", nullable = false)
    private PermissionType permissionType = PermissionType.PERMANENT;

    @org.hibernate.annotations.Type(JsonType.class)
    @Column(name = "schedule_settings", columnDefinition = "json")
    private Map<String, Object> scheduleSettings;

    @Column(name = "justification", columnDefinition = "TEXT")
    private String justification;

    @Convert(converter = RequestStatus.RequestStatusConverter.class)
    @Column(name = "request_status", nullable = false)
    private RequestStatus requestStatus = RequestStatus.PENDING;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "approved_by")
    private User approvedBy;

    @Column(name = "approved_at")
    private LocalDateTime approvedAt;

    @Column(name = "rejection_reason", columnDefinition = "TEXT")
    private String rejectionReason;

    public CameraPermission() {
    }

    /**
     * Whether this permission allows viewing at {@code at}.
     *
     * <p>Every condition must hold: approved, switched on, not soft-deleted, and
     * within the validity window if one is set. A {@code temporary} grant whose
     * {@code access_end_time} has passed stops working here even if nothing has
     * flipped its status to {@code expired} — which matters, because nothing in the
     * source ever does.
     */
    public boolean isActiveAt(LocalDateTime at) {
        if (isDeleted() || !accessGranted || requestStatus != RequestStatus.APPROVED) {
            return false;
        }
        if (accessStartTime != null && at.isBefore(accessStartTime)) {
            return false;
        }
        return accessEndTime == null || !at.isAfter(accessEndTime);
    }

    /** Whether the validity window has passed, whatever the stored status says. */
    public boolean isExpiredAt(LocalDateTime at) {
        return accessEndTime != null && at.isAfter(accessEndTime);
    }

    /** Approves the request and switches access on. */
    public void approve(User approver) {
        this.requestStatus = RequestStatus.APPROVED;
        this.accessGranted = true;
        this.approvedBy = approver;
        this.approvedAt = LocalDateTime.now();
        this.rejectionReason = null;
    }

    /** Rejects the request, leaving access off. */
    public void reject(User approver, String reason) {
        this.requestStatus = RequestStatus.REJECTED;
        this.accessGranted = false;
        this.approvedBy = approver;
        this.approvedAt = LocalDateTime.now();
        this.rejectionReason = reason;
    }

    /**
     * Suspends access without rejecting the request.
     *
     * <p>Distinct from {@link #reject}: the approval stands and can be switched
     * back on without a fresh request.
     */
    public void revoke() {
        this.accessGranted = false;
    }

    public School getSchool() { return school; }

    public void setSchool(School school) { this.school = school; }

    public SchoolCamera getCamera() { return camera; }

    public void setCamera(SchoolCamera camera) { this.camera = camera; }

    public User getParent() { return parent; }

    public void setParent(User parent) { this.parent = parent; }

    public Student getStudent() { return student; }

    public void setStudent(Student student) { this.student = student; }

    public boolean isAccessGranted() { return accessGranted; }

    public void setAccessGranted(boolean accessGranted) { this.accessGranted = accessGranted; }

    public LocalDateTime getAccessStartTime() { return accessStartTime; }

    public void setAccessStartTime(LocalDateTime accessStartTime) {
        this.accessStartTime = accessStartTime;
    }

    public LocalDateTime getAccessEndTime() { return accessEndTime; }

    public void setAccessEndTime(LocalDateTime accessEndTime) { this.accessEndTime = accessEndTime; }

    public PermissionType getPermissionType() { return permissionType; }

    public void setPermissionType(PermissionType permissionType) {
        this.permissionType = permissionType;
    }

    public Map<String, Object> getScheduleSettings() { return scheduleSettings; }

    public void setScheduleSettings(Map<String, Object> scheduleSettings) {
        this.scheduleSettings = scheduleSettings;
    }

    public String getJustification() { return justification; }

    public void setJustification(String justification) { this.justification = justification; }

    public RequestStatus getRequestStatus() { return requestStatus; }

    public void setRequestStatus(RequestStatus requestStatus) { this.requestStatus = requestStatus; }

    public User getApprovedBy() { return approvedBy; }

    public void setApprovedBy(User approvedBy) { this.approvedBy = approvedBy; }

    public LocalDateTime getApprovedAt() { return approvedAt; }

    public void setApprovedAt(LocalDateTime approvedAt) { this.approvedAt = approvedAt; }

    public String getRejectionReason() { return rejectionReason; }

    public void setRejectionReason(String rejectionReason) { this.rejectionReason = rejectionReason; }
}
