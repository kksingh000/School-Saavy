package com.schoolsaavy.media.service;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.schoolsaavy.common.tenancy.TenantContext;
import com.schoolsaavy.media.repository.GalleryAlbumRepository;
import com.schoolsaavy.media.repository.GalleryMediaRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Gallery statistics and filter options.
 *
 * <p>Separate from {@link GalleryService} because these are read-only reporting
 * concerns with their own shapes; folding them in would have made that class the
 * place everything gallery-ish accumulates.
 *
 * <p>The source caches the stats for 1,800 seconds. Not reproduced: the counts are
 * indexed aggregates over one school, and a 30-minute-stale album count is more
 * confusing to an admin who has just uploaded than the query is expensive.
 */
@Service
public class GalleryStatsService {

    /** How many recent albums the stats payload carries — the source's limit. */
    private static final int RECENT_ALBUM_LIMIT = 5;

    private final GalleryAlbumRepository albums;
    private final GalleryMediaRepository media;
    private final MediaStorage storage;

    public GalleryStatsService(GalleryAlbumRepository albums,
                               GalleryMediaRepository media,
                               MediaStorage storage) {
        this.albums = albums;
        this.media = media;
        this.storage = storage;
    }

    @JsonPropertyOrder({"id", "title", "media_count", "cover_image", "class_id",
            "event_id", "created_at"})
    public record RecentAlbum(
            @JsonProperty("id") Long id,
            @JsonProperty("title") String title,
            @JsonProperty("media_count") int mediaCount,
            @JsonProperty("cover_image") String coverImage,
            @JsonProperty("class_id") Long classId,
            @JsonProperty("event_id") Long eventId,
            @JsonProperty("created_at") Instant createdAt
    ) {}

    @JsonPropertyOrder({"id", "name", "full_name"})
    public record ClassOption(
            @JsonProperty("id") Long id,
            @JsonProperty("name") String name,
            @JsonProperty("full_name") String fullName
    ) {}

    @JsonPropertyOrder({"id", "title", "type", "event_date"})
    public record EventOption(
            @JsonProperty("id") Long id,
            @JsonProperty("title") String title,
            @JsonProperty("type") String type,
            @JsonProperty("event_date") LocalDate eventDate
    ) {}

    /**
     * Album and media counts, storage used, and the five most recent albums.
     *
     * <p>Key order matches the source's array literal, since the gallery dashboard
     * renders it directly.
     */
    @Transactional(readOnly = true)
    public Map<String, Object> stats() {
        Long schoolId = TenantContext.requireSchoolId();

        List<RecentAlbum> recent = albums
                .search(schoolId, null, null, null, null, PageRequest.of(0, RECENT_ALBUM_LIMIT))
                .map(a -> new RecentAlbum(
                        a.getId(), a.getTitle(), a.getMediaCount(),
                        // Cover images are normalised to URLs here, as the source
                        // does with buildFileUrl().
                        a.getCoverImage() == null ? null : storage.publicUrl(a.getCoverImage()),
                        a.getClassRoom() == null ? null : a.getClassRoom().getId(),
                        a.getEvent() == null ? null : a.getEvent().getId(),
                        a.getCreatedAt()))
                .getContent();

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("total_albums", albums.countForSchool(schoolId));
        payload.put("total_photos", media.countPhotosForSchool(schoolId));
        payload.put("total_videos", media.countVideosForSchool(schoolId));
        payload.put("recent_albums", recent);
        payload.put("storage_used", media.storageUsedForSchool(schoolId));
        return payload;
    }

    /**
     * Classes that actually have albums.
     *
     * <p>Deliberately not every class: a filter dropdown offering options that
     * return nothing is worse than a short one.
     *
     * <p>{@code name} and {@code full_name} differ only in how the section is
     * joined — {@code "5 - A"} against {@code "5 (A)"} — which is the source's
     * formatting, reproduced because both strings appear in the UI.
     */
    @Transactional(readOnly = true)
    public List<ClassOption> classOptions() {
        Long schoolId = TenantContext.requireSchoolId();

        return albums.findClassesWithAlbums(schoolId).stream()
                .map(row -> {
                    boolean hasSection = row.getSection() != null && !row.getSection().isBlank();
                    return new ClassOption(
                            row.getId(),
                            hasSection ? row.getName() + " - " + row.getSection() : row.getName(),
                            hasSection ? row.getName() + " (" + row.getSection() + ")" : row.getName());
                })
                .toList();
    }

    /** Events that actually have albums. */
    @Transactional(readOnly = true)
    public List<EventOption> eventOptions() {
        Long schoolId = TenantContext.requireSchoolId();

        return albums.findEventsWithAlbums(schoolId).stream()
                .map(row -> new EventOption(
                        row.getId(), row.getTitle(),
                        row.getType() == null ? null : row.getType().getValue(),
                        row.getEventDate()))
                .toList();
    }

    /** Both lists together, for the combined filter-options endpoint. */
    @Transactional(readOnly = true)
    public Map<String, Object> filterOptions() {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("classes", classOptions());
        payload.put("events", eventOptions());
        return payload;
    }
}
