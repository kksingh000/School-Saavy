package com.schoolsaavy.monitoring.domain;

import com.schoolsaavy.academics.domain.ClassRoom;
import com.schoolsaavy.common.persistence.SoftDeletableEntity;
import com.schoolsaavy.identity.domain.School;
import io.hypersistence.utils.hibernate.type.json.JsonType;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Map;

/**
 * {@code school_cameras} — a camera installed on school premises.
 *
 * <p>{@code room_id} points at {@code classes}, not at a separate rooms table: a
 * classroom camera is tied to the class that sits in it. {@code ON DELETE SET
 * NULL}, so removing a class leaves the camera in place, unassigned.
 *
 * <h2>Two orthogonal flags</h2>
 * {@link CameraStatus} is about the device — is it up? {@link PrivacyLevel} is
 * about permission — may anyone watch? Both must allow it before a stream is
 * served, and conflating them would let a {@code disabled} camera be viewed simply
 * because it was online.
 *
 * <p>Stream URLs are credentials in effect: anyone holding one can watch. They are
 * never included in a parent-facing response — see the monitoring service, which
 * issues short-lived signed URLs instead.
 */
@Entity
@Table(name = "school_cameras")
public class SchoolCamera extends SoftDeletableEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "school_id", nullable = false)
    private School school;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "room_id")
    private ClassRoom room;

    @Column(name = "camera_name", nullable = false)
    private String cameraName;

    @Convert(converter = CameraType.CameraTypeConverter.class)
    @Column(name = "camera_type", nullable = false)
    private CameraType cameraType;

    @Column(name = "description", columnDefinition = "TEXT")
    private String description;

    /** The playback URL. Treated as a secret; never serialised to parents. */
    @Column(name = "stream_url", nullable = false)
    private String streamUrl;

    /** The ingest URL the camera publishes to. Also a secret. */
    @Column(name = "rtmp_url")
    private String rtmpUrl;

    @Column(name = "thumbnail_url")
    private String thumbnailUrl;

    @Convert(converter = CameraStatus.CameraStatusConverter.class)
    @Column(name = "status", nullable = false)
    private CameraStatus status = CameraStatus.ACTIVE;

    @Convert(converter = PrivacyLevel.PrivacyLevelConverter.class)
    @Column(name = "privacy_level", nullable = false)
    private PrivacyLevel privacyLevel = PrivacyLevel.RESTRICTED;

    @org.hibernate.annotations.Type(JsonType.class)
    @Column(name = "settings", columnDefinition = "json")
    private Map<String, Object> settings;

    @Column(name = "installation_date", nullable = false)
    private LocalDateTime installationDate;

    @Column(name = "location_description")
    private String locationDescription;

    @Column(name = "latitude", precision = 10, scale = 8)
    private BigDecimal latitude;

    @Column(name = "longitude", precision = 11, scale = 8)
    private BigDecimal longitude;

    public SchoolCamera() {
    }

    /**
     * Whether a stream can be served right now, ignoring who is asking.
     *
     * <p>Both gates must pass: the device up, and viewing not switched off.
     */
    public boolean isStreamable() {
        return status == CameraStatus.ACTIVE
                && privacyLevel != PrivacyLevel.DISABLED
                && !isDeleted();
    }

    /** Whether a parent could ever be granted access, permissions aside. */
    public boolean isParentViewable() {
        return isStreamable() && privacyLevel.allowsParentAccess();
    }

    public School getSchool() { return school; }

    public void setSchool(School school) { this.school = school; }

    public ClassRoom getRoom() { return room; }

    public void setRoom(ClassRoom room) { this.room = room; }

    public String getCameraName() { return cameraName; }

    public void setCameraName(String cameraName) { this.cameraName = cameraName; }

    public CameraType getCameraType() { return cameraType; }

    public void setCameraType(CameraType cameraType) { this.cameraType = cameraType; }

    public String getDescription() { return description; }

    public void setDescription(String description) { this.description = description; }

    public String getStreamUrl() { return streamUrl; }

    public void setStreamUrl(String streamUrl) { this.streamUrl = streamUrl; }

    public String getRtmpUrl() { return rtmpUrl; }

    public void setRtmpUrl(String rtmpUrl) { this.rtmpUrl = rtmpUrl; }

    public String getThumbnailUrl() { return thumbnailUrl; }

    public void setThumbnailUrl(String thumbnailUrl) { this.thumbnailUrl = thumbnailUrl; }

    public CameraStatus getStatus() { return status; }

    public void setStatus(CameraStatus status) { this.status = status; }

    public PrivacyLevel getPrivacyLevel() { return privacyLevel; }

    public void setPrivacyLevel(PrivacyLevel privacyLevel) { this.privacyLevel = privacyLevel; }

    public Map<String, Object> getSettings() { return settings; }

    public void setSettings(Map<String, Object> settings) { this.settings = settings; }

    public LocalDateTime getInstallationDate() { return installationDate; }

    public void setInstallationDate(LocalDateTime installationDate) {
        this.installationDate = installationDate;
    }

    public String getLocationDescription() { return locationDescription; }

    public void setLocationDescription(String locationDescription) {
        this.locationDescription = locationDescription;
    }

    public BigDecimal getLatitude() { return latitude; }

    public void setLatitude(BigDecimal latitude) { this.latitude = latitude; }

    public BigDecimal getLongitude() { return longitude; }

    public void setLongitude(BigDecimal longitude) { this.longitude = longitude; }
}
