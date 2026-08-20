package com.schoolsaavy.monitoring.domain;

import com.schoolsaavy.common.persistence.BaseEntity;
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

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Map;

/**
 * {@code camera_access_logs} — an audit record of someone watching a camera.
 *
 * <p>Written for <b>denials as well as successes</b>: a parent trying to view a
 * camera they have no permission for produces a {@code denied} row. That is the
 * point of the table — it is the evidence trail for a feature that points cameras
 * at children.
 *
 * <p>Records are append-only. Nothing in the application updates one after its
 * session is closed, and nothing deletes them.
 */
@Entity
@Table(name = "camera_access_logs")
public class CameraAccessLog extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "camera_id", nullable = false)
    private SchoolCamera camera;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "parent_id", nullable = false)
    private User parent;

    /** Nullable: a denial may occur before any child is identified. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "student_id")
    private Student student;

    @Column(name = "access_start_time", nullable = false)
    private LocalDateTime accessStartTime;

    @Column(name = "access_end_time")
    private LocalDateTime accessEndTime;

    /** Derived on close rather than computed on read, so reports need no maths. */
    @Column(name = "duration_seconds")
    private Integer durationSeconds;

    /** {@code VARCHAR(45)} — wide enough for IPv6. */
    @Column(name = "ip_address", nullable = false, length = 45)
    private String ipAddress;

    @Column(name = "user_agent")
    private String userAgent;

    @Column(name = "device_type")
    private String deviceType;

    @Convert(converter = AccessResult.AccessResultConverter.class)
    @Column(name = "access_result", nullable = false)
    private AccessResult accessResult = AccessResult.SUCCESS;

    @Column(name = "error_message", columnDefinition = "TEXT")
    private String errorMessage;

    @org.hibernate.annotations.Type(JsonType.class)
    @Column(name = "session_metadata", columnDefinition = "json")
    private Map<String, Object> sessionMetadata;

    public CameraAccessLog() {
    }

    /**
     * Closes a viewing session and records how long it lasted.
     *
     * <p>Clamped at zero: a clock adjustment mid-session must not write a negative
     * duration into a table people run reports over.
     */
    public void close(LocalDateTime endedAt) {
        this.accessEndTime = endedAt;
        if (accessStartTime != null) {
            long seconds = Duration.between(accessStartTime, endedAt).getSeconds();
            this.durationSeconds = (int) Math.max(0, seconds);
        }
    }

    public boolean isOpen() {
        return accessEndTime == null;
    }

    public SchoolCamera getCamera() { return camera; }

    public void setCamera(SchoolCamera camera) { this.camera = camera; }

    public User getParent() { return parent; }

    public void setParent(User parent) { this.parent = parent; }

    public Student getStudent() { return student; }

    public void setStudent(Student student) { this.student = student; }

    public LocalDateTime getAccessStartTime() { return accessStartTime; }

    public void setAccessStartTime(LocalDateTime accessStartTime) {
        this.accessStartTime = accessStartTime;
    }

    public LocalDateTime getAccessEndTime() { return accessEndTime; }

    public void setAccessEndTime(LocalDateTime accessEndTime) { this.accessEndTime = accessEndTime; }

    public Integer getDurationSeconds() { return durationSeconds; }

    public void setDurationSeconds(Integer durationSeconds) { this.durationSeconds = durationSeconds; }

    public String getIpAddress() { return ipAddress; }

    public void setIpAddress(String ipAddress) { this.ipAddress = ipAddress; }

    public String getUserAgent() { return userAgent; }

    public void setUserAgent(String userAgent) { this.userAgent = userAgent; }

    public String getDeviceType() { return deviceType; }

    public void setDeviceType(String deviceType) { this.deviceType = deviceType; }

    public AccessResult getAccessResult() { return accessResult; }

    public void setAccessResult(AccessResult accessResult) { this.accessResult = accessResult; }

    public String getErrorMessage() { return errorMessage; }

    public void setErrorMessage(String errorMessage) { this.errorMessage = errorMessage; }

    public Map<String, Object> getSessionMetadata() { return sessionMetadata; }

    public void setSessionMetadata(Map<String, Object> sessionMetadata) {
        this.sessionMetadata = sessionMetadata;
    }
}
