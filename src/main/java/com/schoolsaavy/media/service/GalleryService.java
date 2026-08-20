package com.schoolsaavy.media.service;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.schoolsaavy.academics.repository.ClassRoomRepository;
import com.schoolsaavy.academics.repository.ClassStudentRepository;
import com.schoolsaavy.common.exception.ApiExceptions;
import com.schoolsaavy.common.tenancy.TenantContext;
import com.schoolsaavy.identity.domain.School;
import com.schoolsaavy.identity.domain.User;
import com.schoolsaavy.identity.repository.ParentStudentRepository;
import com.schoolsaavy.identity.repository.SchoolRepository;
import com.schoolsaavy.identity.repository.UserRepository;
import com.schoolsaavy.media.domain.AlbumStatus;
import com.schoolsaavy.media.domain.GalleryAlbum;
import com.schoolsaavy.media.domain.GalleryMedia;
import com.schoolsaavy.media.domain.MediaType;
import com.schoolsaavy.media.repository.GalleryAlbumRepository;
import com.schoolsaavy.media.repository.GalleryMediaRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Gallery albums and their media.
 *
 * <p>Parent access is decided the same way camera access is: by the classes their
 * children are actively enrolled in. A named {@code student_id} is verified to
 * belong to the requesting parent before it confers anything.
 */
@Service
public class GalleryService {

    private final GalleryAlbumRepository albums;
    private final GalleryMediaRepository media;
    private final MediaStorage storage;
    private final SchoolRepository schools;
    private final UserRepository users;
    private final ClassRoomRepository classes;
    private final ClassStudentRepository enrolments;
    private final ParentStudentRepository parentStudents;

    public GalleryService(GalleryAlbumRepository albums,
                          GalleryMediaRepository media,
                          MediaStorage storage,
                          SchoolRepository schools,
                          UserRepository users,
                          ClassRoomRepository classes,
                          ClassStudentRepository enrolments,
                          ParentStudentRepository parentStudents) {
        this.albums = albums;
        this.media = media;
        this.storage = storage;
        this.schools = schools;
        this.users = users;
        this.classes = classes;
        this.enrolments = enrolments;
        this.parentStudents = parentStudents;
    }

    // --- response shapes -----------------------------------------------------

    @JsonPropertyOrder({"id", "school_id", "class_id", "class_name", "academic_year_id",
            "event_id", "title", "description", "event_date", "status", "media_count",
            "cover_image", "cover_image_url", "is_public", "created_by",
            "created_by_name", "created_at", "updated_at"})
    public record AlbumResponse(
            @JsonProperty("id") Long id,
            @JsonProperty("school_id") Long schoolId,
            @JsonProperty("class_id") Long classId,
            @JsonProperty("class_name") String className,
            @JsonProperty("academic_year_id") Long academicYearId,
            @JsonProperty("event_id") Long eventId,
            @JsonProperty("title") String title,
            @JsonProperty("description") String description,
            @JsonProperty("event_date") LocalDate eventDate,
            @JsonProperty("status") String status,
            @JsonProperty("media_count") int mediaCount,
            @JsonProperty("cover_image") String coverImage,
            @JsonProperty("cover_image_url") String coverImageUrl,
            @JsonProperty("is_public") boolean publicAlbum,
            @JsonProperty("created_by") Long createdBy,
            @JsonProperty("created_by_name") String createdByName,
            @JsonProperty("created_at") Instant createdAt,
            @JsonProperty("updated_at") Instant updatedAt
    ) {}

    @JsonPropertyOrder({"id", "album_id", "type", "title", "description", "file_name",
            "file_url", "thumbnail_url", "mime_type", "file_size", "views_count",
            "downloads_count", "sort_order", "is_featured", "status",
            "uploaded_by", "uploaded_by_name", "created_at"})
    public record MediaResponse(
            @JsonProperty("id") Long id,
            @JsonProperty("album_id") Long albumId,
            @JsonProperty("type") String type,
            @JsonProperty("title") String title,
            @JsonProperty("description") String description,
            @JsonProperty("file_name") String fileName,
            @JsonProperty("file_url") String fileUrl,
            @JsonProperty("thumbnail_url") String thumbnailUrl,
            @JsonProperty("mime_type") String mimeType,
            @JsonProperty("file_size") long fileSize,
            @JsonProperty("views_count") int viewsCount,
            @JsonProperty("downloads_count") int downloadsCount,
            @JsonProperty("sort_order") int sortOrder,
            @JsonProperty("is_featured") boolean featured,
            @JsonProperty("status") String status,
            @JsonProperty("uploaded_by") Long uploadedBy,
            @JsonProperty("uploaded_by_name") String uploadedByName,
            @JsonProperty("created_at") Instant createdAt
    ) {}

    public record AlbumInput(
            Long classId, Long academicYearId, Long eventId,
            String title, String description, LocalDate eventDate,
            String status, Boolean publicAlbum, String coverImage
    ) {}

    // --- albums --------------------------------------------------------------

    @Transactional(readOnly = true)
    public Page<AlbumResponse> list(Long classId, Long academicYearId, Long eventId,
                                    String status, int page, int perPage) {
        Long schoolId = TenantContext.requireSchoolId();

        return albums.search(schoolId, classId, academicYearId, eventId,
                        status == null ? null : AlbumStatus.fromValue(status),
                        PageRequest.of(page, perPage))
                .map(this::toResponse);
    }

    /** Albums visible to a parent, by their children's active enrolments. */
    @Transactional(readOnly = true)
    public Page<AlbumResponse> visibleToParent(Long parentUserId, Long studentId,
                                               int page, int perPage) {
        Long schoolId = TenantContext.requireSchoolId();
        Set<Long> classIds = childClassIds(parentUserId, schoolId, studentId);

        if (classIds.isEmpty()) {
            return Page.empty(PageRequest.of(page, perPage));
        }
        return albums.findVisibleToParent(schoolId, classIds, PageRequest.of(page, perPage))
                .map(this::toResponse);
    }

    @Transactional(readOnly = true)
    public AlbumResponse get(Long id) {
        return toResponse(load(id));
    }

    /**
     * Media inside an album, but only if the album is one this parent may see.
     *
     * <p>The visibility check is repeated here rather than assumed from an earlier
     * listing call: knowing an album id is not authorisation to read it, and a
     * child who has since left the class must stop conferring access.
     */
    @Transactional(readOnly = true)
    public Page<MediaResponse> mediaVisibleToParent(Long parentUserId, Long albumId,
                                                    String type, int page, int perPage) {
        Long schoolId = TenantContext.requireSchoolId();
        GalleryAlbum album = load(albumId);

        Set<Long> classIds = childClassIds(parentUserId, schoolId, null);

        if (!album.isVisibleToParents() || !classIds.contains(album.getClassRoom().getId())) {
            // Deliberately a 404, not a 403: telling a parent an album exists but
            // is not theirs leaks which classes hold albums.
            throw new ApiExceptions.ResourceNotFound("App\\Models\\GalleryAlbum", albumId);
        }

        return media.findInAlbum(albumId,
                        type == null ? null : MediaType.fromValue(type),
                        PageRequest.of(page, perPage))
                .map(this::toResponse);
    }

    @Transactional
    public AlbumResponse create(AlbumInput input, Long createdByUserId) {
        Long schoolId = TenantContext.requireSchoolId();
        School school = schools.findById(schoolId)
                .orElseThrow(() -> new ApiExceptions.ResourceNotFound("School not found"));
        User creator = users.findById(createdByUserId)
                .orElseThrow(() -> new ApiExceptions.ResourceNotFound(
                        "App\\Models\\User", createdByUserId));

        GalleryAlbum album = new GalleryAlbum();
        album.setSchool(school);
        album.setCreatedBy(creator);
        album.setClassRoom(classes.findByIdAndSchoolId(input.classId(), schoolId)
                .orElseThrow(() -> ApiExceptions.Validation.of(
                        "class_id", "The selected class id is invalid.")));
        apply(album, input);

        return toResponse(albums.save(album));
    }

    @Transactional
    public AlbumResponse update(Long id, AlbumInput input) {
        GalleryAlbum album = load(id);
        Long schoolId = album.getSchool().getId();

        if (input.classId() != null) {
            album.setClassRoom(classes.findByIdAndSchoolId(input.classId(), schoolId)
                    .orElseThrow(() -> ApiExceptions.Validation.of(
                            "class_id", "The selected class id is invalid.")));
        }
        apply(album, input);
        return toResponse(albums.save(album));
    }

    /**
     * Deletes an album and everything in it.
     *
     * <p>Stored files are removed after the rows, not before: a failed delete
     * leaves an orphaned file, which is recoverable, whereas the reverse leaves a
     * row pointing at nothing, which is not.
     */
    @Transactional
    public void delete(Long id) {
        GalleryAlbum album = load(id);

        List<GalleryMedia> contents = media.findInAlbum(
                album.getId(), null, PageRequest.of(0, Integer.MAX_VALUE)).getContent();
        List<String> paths = contents.stream().map(GalleryMedia::getFilePath).toList();
        List<String> thumbnails = contents.stream()
                .map(GalleryMedia::getThumbnailPath)
                .filter(java.util.Objects::nonNull)
                .toList();

        media.deleteAll(contents);
        albums.delete(album);

        paths.forEach(storage::deleteQuietly);
        thumbnails.forEach(storage::deleteQuietly);
    }

    // --- media ---------------------------------------------------------------

    @Transactional(readOnly = true)
    public Page<MediaResponse> mediaIn(Long albumId, String type, int page, int perPage) {
        load(albumId);   // tenant check
        return media.findInAlbum(albumId,
                        type == null ? null : MediaType.fromValue(type),
                        PageRequest.of(page, perPage))
                .map(this::toResponse);
    }

    /**
     * Records an uploaded file against an album.
     *
     * <p>The bytes are already stored by the time this runs — see
     * {@link MediaStorage}. This writes the row and refreshes the album's counter
     * from the rows themselves rather than incrementing, so two concurrent uploads
     * cannot leave it wrong.
     */
    @Transactional
    public MediaResponse addMedia(Long albumId, MediaStorage.StoredFile file,
                                  String title, String description, Long uploadedByUserId) {
        GalleryAlbum album = load(albumId);
        User uploader = users.findById(uploadedByUserId)
                .orElseThrow(() -> new ApiExceptions.ResourceNotFound(
                        "App\\Models\\User", uploadedByUserId));

        GalleryMedia item = new GalleryMedia();
        item.setAlbum(album);
        item.setUploadedBy(uploader);
        item.setType(file.mediaType());
        item.setTitle(title);
        item.setDescription(description);
        item.setFilePath(file.path());
        item.setFileName(file.originalName());
        item.setMimeType(file.mimeType());
        item.setFileSize(file.sizeBytes());
        item.setThumbnailPath(file.thumbnailPath());
        item.setSortOrder(media.highestSortOrder(albumId) + 1);

        GalleryMedia saved = media.save(item);
        media.flush();
        albums.refreshMediaCount(albumId);

        // The first upload becomes the cover unless one was chosen.
        if (album.getCoverImage() == null) {
            album.setCoverImage(saved.getFilePath());
            albums.save(album);
        }

        return toResponse(saved);
    }

    @Transactional
    public void deleteMedia(Long albumId, Long mediaId) {
        Long schoolId = TenantContext.requireSchoolId();
        GalleryMedia item = media.findInAlbum(mediaId, albumId, schoolId)
                .orElseThrow(() -> new ApiExceptions.ResourceNotFound(
                        "App\\Models\\GalleryMedia", mediaId));

        String path = item.getFilePath();
        String thumbnail = item.getThumbnailPath();

        media.delete(item);
        media.flush();
        albums.refreshMediaCount(albumId);

        storage.deleteQuietly(path);
        if (thumbnail != null) {
            storage.deleteQuietly(thumbnail);
        }
    }

    /** Bumps the view counter. Fire-and-forget; a lost count is not worth a lock. */
    @Transactional
    public void recordView(Long mediaId) {
        media.incrementViews(mediaId);
    }

    @Transactional
    public void recordDownload(Long mediaId) {
        media.incrementDownloads(mediaId);
    }

    /**
     * Stores an uploaded file, resolving the album's tenant first.
     *
     * <p>Sits here rather than on the controller so the album is tenant-checked
     * <em>before</em> any bytes are written — otherwise a caller could have a file
     * stored under another school's prefix and only then be refused.
     */
    @Transactional(readOnly = true)
    public MediaStorage.StoredFile store(Long albumId, String originalName,
                                         String mimeType, long size,
                                         java.io.InputStream content) {
        GalleryAlbum album = load(albumId);
        return storage.store(album.getSchool().getId(), album.getId(),
                originalName, mimeType, size, content);
    }

    // --- helpers -------------------------------------------------------------

    private void apply(GalleryAlbum album, AlbumInput input) {
        if (input.title() != null) {
            album.setTitle(input.title());
        }
        if (input.description() != null) {
            album.setDescription(input.description());
        }
        if (input.eventDate() != null) {
            album.setEventDate(input.eventDate());
        }
        if (input.status() != null) {
            album.setStatus(AlbumStatus.fromValue(input.status()));
        }
        if (input.publicAlbum() != null) {
            album.setPublicAlbum(input.publicAlbum());
        }
        if (input.coverImage() != null) {
            album.setCoverImage(input.coverImage());
        }
    }

    private Set<Long> childClassIds(Long parentUserId, Long schoolId, Long studentId) {
        List<Long> studentIds = studentId != null
                ? parentStudents.findOwnedStudentId(parentUserId, studentId, schoolId)
                : parentStudents.findStudentIdsForParentUser(parentUserId, schoolId);

        if (studentIds.isEmpty()) {
            return Set.of();
        }
        return new LinkedHashSet<>(enrolments.findActiveClassIdsForStudents(studentIds));
    }

    private GalleryAlbum load(Long id) {
        Long schoolId = TenantContext.requireSchoolId();
        return albums.findByIdAndSchoolId(id, schoolId)
                .orElseThrow(() -> new ApiExceptions.ResourceNotFound(
                        "App\\Models\\GalleryAlbum", id));
    }

    private AlbumResponse toResponse(GalleryAlbum a) {
        return new AlbumResponse(
                a.getId(), a.getSchool().getId(),
                a.getClassRoom().getId(), a.getClassRoom().getName(),
                a.getAcademicYear() == null ? null : a.getAcademicYear().getId(),
                a.getEvent() == null ? null : a.getEvent().getId(),
                a.getTitle(), a.getDescription(), a.getEventDate(),
                a.getStatus() == null ? null : a.getStatus().getValue(),
                a.getMediaCount(), a.getCoverImage(),
                // Storage keys are turned into URLs here, not stored as URLs, so
                // moving buckets or adding a CDN needs no data migration.
                a.getCoverImage() == null ? null : storage.publicUrl(a.getCoverImage()),
                a.isPublicAlbum(),
                a.getCreatedBy() == null ? null : a.getCreatedBy().getId(),
                a.getCreatedBy() == null ? null : a.getCreatedBy().getName(),
                a.getCreatedAt(), a.getUpdatedAt());
    }

    private MediaResponse toResponse(GalleryMedia m) {
        return new MediaResponse(
                m.getId(), m.getAlbum().getId(),
                m.getType() == null ? null : m.getType().getValue(),
                m.getTitle(), m.getDescription(), m.getFileName(),
                storage.publicUrl(m.getFilePath()),
                m.getThumbnailPath() == null ? null : storage.publicUrl(m.getThumbnailPath()),
                m.getMimeType(), m.getFileSize(),
                m.getViewsCount(), m.getDownloadsCount(), m.getSortOrder(),
                m.isFeatured(),
                m.getStatus() == null ? null : m.getStatus().getValue(),
                m.getUploadedBy() == null ? null : m.getUploadedBy().getId(),
                m.getUploadedBy() == null ? null : m.getUploadedBy().getName(),
                m.getCreatedAt());
    }
}
