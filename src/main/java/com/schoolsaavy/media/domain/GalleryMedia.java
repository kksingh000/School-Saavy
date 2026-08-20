package com.schoolsaavy.media.domain;

import com.schoolsaavy.common.persistence.BaseEntity;
import com.schoolsaavy.identity.domain.User;
import io.hypersistence.utils.hibernate.type.json.JsonType;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.util.Map;

/**
 * {@code gallery_media} — one photo or video inside an album.
 *
 * <p>Carries no {@code school_id}: tenancy comes through the album, so every
 * school-scoped query joins rather than trusting the uploader's school.
 *
 * <p>{@code file_path} is a storage key, not a URL. The public URL is built at
 * serialisation time from the configured storage base, so moving buckets or
 * putting a CDN in front does not require rewriting rows.
 */
@Entity
@Table(name = "gallery_media")
public class GalleryMedia extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "album_id", nullable = false)
    private GalleryAlbum album;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "uploaded_by", nullable = false)
    private User uploadedBy;

    @Convert(converter = MediaType.MediaTypeConverter.class)
    @Column(name = "type", nullable = false)
    private MediaType type;

    @Column(name = "title")
    private String title;

    @Column(name = "description", columnDefinition = "TEXT")
    private String description;

    /** Storage key, e.g. {@code gallery/7/42/photo.jpg}. Not a URL. */
    @Column(name = "file_path", nullable = false)
    private String filePath;

    /** The name the file was uploaded under, shown on download. */
    @Column(name = "file_name", nullable = false)
    private String fileName;

    @Column(name = "mime_type", nullable = false)
    private String mimeType;

    @Column(name = "file_size", nullable = false)
    private long fileSize;

    @Column(name = "thumbnail_path")
    private String thumbnailPath;

    @org.hibernate.annotations.Type(JsonType.class)
    @Column(name = "metadata", columnDefinition = "json")
    private Map<String, Object> metadata;

    @Column(name = "views_count", nullable = false)
    private int viewsCount;

    @Column(name = "downloads_count", nullable = false)
    private int downloadsCount;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    @Column(name = "is_featured", nullable = false)
    private boolean featured;

    @Convert(converter = MediaStatus.MediaStatusConverter.class)
    @Column(name = "status", nullable = false)
    private MediaStatus status = MediaStatus.ACTIVE;

    public GalleryMedia() {
    }

    /** Whether the file is ready to be served. */
    public boolean isServable() {
        return status == MediaStatus.ACTIVE;
    }

    public GalleryAlbum getAlbum() { return album; }

    public void setAlbum(GalleryAlbum album) { this.album = album; }

    public User getUploadedBy() { return uploadedBy; }

    public void setUploadedBy(User uploadedBy) { this.uploadedBy = uploadedBy; }

    public MediaType getType() { return type; }

    public void setType(MediaType type) { this.type = type; }

    public String getTitle() { return title; }

    public void setTitle(String title) { this.title = title; }

    public String getDescription() { return description; }

    public void setDescription(String description) { this.description = description; }

    public String getFilePath() { return filePath; }

    public void setFilePath(String filePath) { this.filePath = filePath; }

    public String getFileName() { return fileName; }

    public void setFileName(String fileName) { this.fileName = fileName; }

    public String getMimeType() { return mimeType; }

    public void setMimeType(String mimeType) { this.mimeType = mimeType; }

    public long getFileSize() { return fileSize; }

    public void setFileSize(long fileSize) { this.fileSize = fileSize; }

    public String getThumbnailPath() { return thumbnailPath; }

    public void setThumbnailPath(String thumbnailPath) { this.thumbnailPath = thumbnailPath; }

    public Map<String, Object> getMetadata() { return metadata; }

    public void setMetadata(Map<String, Object> metadata) { this.metadata = metadata; }

    public int getViewsCount() { return viewsCount; }

    public void setViewsCount(int viewsCount) { this.viewsCount = viewsCount; }

    public int getDownloadsCount() { return downloadsCount; }

    public void setDownloadsCount(int downloadsCount) { this.downloadsCount = downloadsCount; }

    public int getSortOrder() { return sortOrder; }

    public void setSortOrder(int sortOrder) { this.sortOrder = sortOrder; }

    public boolean isFeatured() { return featured; }

    public void setFeatured(boolean featured) { this.featured = featured; }

    public MediaStatus getStatus() { return status; }

    public void setStatus(MediaStatus status) { this.status = status; }
}
