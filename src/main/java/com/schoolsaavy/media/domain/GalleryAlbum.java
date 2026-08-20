package com.schoolsaavy.media.domain;

import com.schoolsaavy.academics.domain.AcademicYear;
import com.schoolsaavy.academics.domain.ClassRoom;
import com.schoolsaavy.common.persistence.BaseEntity;
import com.schoolsaavy.communication.domain.Event;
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
import java.util.Map;

/**
 * {@code gallery_albums} — a set of photos or videos from a school occasion.
 *
 * <p>Always belongs to a class ({@code class_id} is {@code NOT NULL}), which is
 * how a parent's access is decided: they see albums for the classes their children
 * are enrolled in.
 *
 * <p>{@code media_count} is a denormalised counter maintained on upload and
 * delete, so a listing does not have to count rows per album.
 */
@Entity
@Table(name = "gallery_albums")
public class GalleryAlbum extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "school_id", nullable = false)
    private School school;

    /** Added later by {@code 2025_08_17_000005}; older albums have none. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "academic_year_id")
    private AcademicYear academicYear;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "class_id", nullable = false)
    private ClassRoom classRoom;

    /** Optional link to the calendar event the album documents. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "event_id")
    private Event event;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "created_by", nullable = false)
    private User createdBy;

    @Column(name = "title", nullable = false)
    private String title;

    @Column(name = "description", columnDefinition = "TEXT")
    private String description;

    @Column(name = "event_date", nullable = false)
    private LocalDate eventDate;

    @Convert(converter = AlbumStatus.AlbumStatusConverter.class)
    @Column(name = "status", nullable = false)
    private AlbumStatus status = AlbumStatus.ACTIVE;

    /**
     * Denormalised count of {@code gallery_media} rows.
     *
     * <p>Maintained by the service on upload and delete rather than trusted from
     * the client.
     */
    @Column(name = "media_count", nullable = false)
    private int mediaCount;

    @Column(name = "cover_image")
    private String coverImage;

    @Column(name = "is_public", nullable = false)
    private boolean publicAlbum = true;

    @org.hibernate.annotations.Type(JsonType.class)
    @Column(name = "visibility_settings", columnDefinition = "json")
    private Map<String, Object> visibilitySettings;

    public GalleryAlbum() {
    }

    /** Whether parents may see this album at all. */
    public boolean isVisibleToParents() {
        return publicAlbum && status == AlbumStatus.ACTIVE;
    }

    /** Keeps the denormalised counter in step. Never goes negative. */
    public void adjustMediaCount(int delta) {
        this.mediaCount = Math.max(0, this.mediaCount + delta);
    }

    public School getSchool() { return school; }

    public void setSchool(School school) { this.school = school; }

    public AcademicYear getAcademicYear() { return academicYear; }

    public void setAcademicYear(AcademicYear academicYear) { this.academicYear = academicYear; }

    public ClassRoom getClassRoom() { return classRoom; }

    public void setClassRoom(ClassRoom classRoom) { this.classRoom = classRoom; }

    public Event getEvent() { return event; }

    public void setEvent(Event event) { this.event = event; }

    public User getCreatedBy() { return createdBy; }

    public void setCreatedBy(User createdBy) { this.createdBy = createdBy; }

    public String getTitle() { return title; }

    public void setTitle(String title) { this.title = title; }

    public String getDescription() { return description; }

    public void setDescription(String description) { this.description = description; }

    public LocalDate getEventDate() { return eventDate; }

    public void setEventDate(LocalDate eventDate) { this.eventDate = eventDate; }

    public AlbumStatus getStatus() { return status; }

    public void setStatus(AlbumStatus status) { this.status = status; }

    public int getMediaCount() { return mediaCount; }

    public void setMediaCount(int mediaCount) { this.mediaCount = mediaCount; }

    public String getCoverImage() { return coverImage; }

    public void setCoverImage(String coverImage) { this.coverImage = coverImage; }

    public boolean isPublicAlbum() { return publicAlbum; }

    public void setPublicAlbum(boolean publicAlbum) { this.publicAlbum = publicAlbum; }

    public Map<String, Object> getVisibilitySettings() { return visibilitySettings; }

    public void setVisibilitySettings(Map<String, Object> visibilitySettings) {
        this.visibilitySettings = visibilitySettings;
    }
}
