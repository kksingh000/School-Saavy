package com.schoolsaavy.media.api;

import com.schoolsaavy.common.security.AuthenticatedUser;
import com.schoolsaavy.common.web.ApiResponse;
import com.schoolsaavy.common.web.LaravelPage;
import com.schoolsaavy.common.web.RequestPagination;
import com.schoolsaavy.media.service.GalleryService;
import com.schoolsaavy.media.service.GalleryService.AlbumInput;
import com.schoolsaavy.media.service.GalleryStatsService;
import com.schoolsaavy.media.service.MediaStorage;
import com.schoolsaavy.platform.access.RequireModule;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.LocalDate;

/**
 * {@code /api/gallery/*} — photo and video albums, admin side.
 *
 * <p>Gated on the {@code gallery-management} module — <b>not</b>
 * {@code communication}, which gates events. The two are separate subscriptions and
 * the source checks {@code gallery-management} in every handler here.
 *
 * <h2>Four envelope shapes across eleven endpoints</h2>
 * The album CRUD endpoints use the standard {@code {status, message, data}}, but
 * {@code classes}, {@code events} and {@code stats} return {@code {success, data}}
 * instead — a shape used nowhere else in the API. Preserved: the gallery UI parses
 * them as they are.
 */
@RestController
@RequestMapping("/api/gallery")
@RequireModule("gallery-management")
@Tag(name = "Gallery")
public class GalleryController {

    private final GalleryService gallery;
    private final GalleryStatsService stats;

    public GalleryController(GalleryService gallery, GalleryStatsService stats) {
        this.gallery = gallery;
        this.stats = stats;
    }

    /**
     * The {@code {success, data}} envelope three of these endpoints use.
     *
     * <p>Not the standard {@code {status, message, data}}. Preserved because the
     * gallery UI parses it as-is; normalising would be tidier and would break it.
     */
    public record SuccessEnvelope<T>(
            @com.fasterxml.jackson.annotation.JsonProperty("success") boolean success,
            @com.fasterxml.jackson.annotation.JsonProperty("data") T data
    ) {
        static <T> SuccessEnvelope<T> of(T data) {
            return new SuccessEnvelope<>(true, data);
        }
    }

    // --- filters and statistics ----------------------------------------------

    /**
     * Classes that have albums, for a filter dropdown.
     *
     * <p>Uses the {@code {success, data}} envelope, as the source does here.
     */
    @GetMapping("/classes")
    @Operation(summary = "Classes that have gallery albums")
    public ResponseEntity<SuccessEnvelope<java.util.List<GalleryStatsService.ClassOption>>>
    getClasses() {
        return ResponseEntity.ok(SuccessEnvelope.of(stats.classOptions()));
    }

    @GetMapping("/events")
    @Operation(summary = "Events that have gallery albums")
    public ResponseEntity<SuccessEnvelope<java.util.List<GalleryStatsService.EventOption>>>
    getEvents() {
        return ResponseEntity.ok(SuccessEnvelope.of(stats.eventOptions()));
    }

    /**
     * Both filter lists together.
     *
     * <p>Unlike its two neighbours this one uses the <em>standard</em> envelope —
     * the source's inconsistency, preserved.
     */
    @GetMapping("/filter-options")
    @Operation(summary = "Classes and events that have albums")
    public ResponseEntity<ApiResponse<java.util.Map<String, Object>>> filterOptions() {
        return ResponseEntity.ok(ApiResponse.success(
                stats.filterOptions(), "Gallery filter options retrieved successfully"));
    }

    @GetMapping("/stats")
    @Operation(summary = "Album and media counts, storage used, recent albums")
    public ResponseEntity<SuccessEnvelope<java.util.Map<String, Object>>> getStats() {
        return ResponseEntity.ok(SuccessEnvelope.of(stats.stats()));
    }

    public record AlbumBody(
            @NotNull(message = "The class id field is required.") Long class_id,

            @NotBlank(message = "The title field is required.")
            @Size(max = 255, message = "The title field must not be greater than 255 characters.")
            String title,

            @NotNull(message = "The event date field is required.") LocalDate event_date,

            Long academic_year_id,
            Long event_id,
            String description,
            String status,
            Boolean is_public,
            String cover_image
    ) {
        AlbumInput toInput() {
            return new AlbumInput(class_id, academic_year_id, event_id, title,
                    description, event_date, status, is_public, cover_image);
        }
    }

    // --- albums --------------------------------------------------------------

    @GetMapping
    @Operation(summary = "List gallery albums")
    public ResponseEntity<ApiResponse<LaravelPage<GalleryService.AlbumResponse>>> index(
            @RequestParam(name = "class_id", required = false) Long classId,
            @RequestParam(name = "academic_year_id", required = false) Long academicYearId,
            @RequestParam(name = "event_id", required = false) Long eventId,
            @RequestParam(required = false) String status,
            @RequestParam(name = "page", defaultValue = "1") int page,
            @RequestParam(name = "per_page", defaultValue = "15") int perPage,
            HttpServletRequest request) {

        var result = gallery.list(classId, academicYearId, eventId, status, page - 1, perPage);
        return ResponseEntity.ok(ApiResponse.success(
                LaravelPage.from(result, RequestPagination.requestUrl(request),
                        RequestPagination.queryParams(request)),
                "Gallery albums retrieved successfully"));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get an album")
    public ResponseEntity<ApiResponse<GalleryService.AlbumResponse>> show(@PathVariable Long id) {
        return ResponseEntity.ok(ApiResponse.success(
                gallery.get(id), "Gallery album retrieved successfully"));
    }

    @PostMapping
    @Operation(summary = "Create an album")
    public ResponseEntity<ApiResponse<GalleryService.AlbumResponse>> store(
            @Valid @RequestBody AlbumBody body,
            @AuthenticationPrincipal AuthenticatedUser principal) {

        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(
                gallery.create(body.toInput(), principal.userId()),
                "Gallery album created successfully"));
    }

    @PutMapping("/{id}")
    @Operation(summary = "Update an album")
    public ResponseEntity<ApiResponse<GalleryService.AlbumResponse>> update(
            @PathVariable Long id, @Valid @RequestBody AlbumBody body) {

        return ResponseEntity.ok(ApiResponse.success(
                gallery.update(id, body.toInput()), "Gallery album updated successfully"));
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Delete an album and everything in it")
    public ResponseEntity<ApiResponse<Object>> destroy(@PathVariable Long id) {
        gallery.delete(id);
        return ResponseEntity.ok(ApiResponse.success(null, "Gallery album deleted successfully"));
    }

    // --- media ---------------------------------------------------------------

    @GetMapping("/{albumId}/media")
    @Operation(summary = "List an album's media")
    public ResponseEntity<ApiResponse<LaravelPage<GalleryService.MediaResponse>>> albumMedia(
            @PathVariable Long albumId,
            @RequestParam(required = false) String type,
            @RequestParam(name = "page", defaultValue = "1") int page,
            @RequestParam(name = "per_page", defaultValue = "15") int perPage,
            HttpServletRequest request) {

        var result = gallery.mediaIn(albumId, type, page - 1, perPage);
        return ResponseEntity.ok(ApiResponse.success(
                LaravelPage.from(result, RequestPagination.requestUrl(request),
                        RequestPagination.queryParams(request)),
                "Album media retrieved successfully"));
    }

    /**
     * Uploads a file into an album.
     *
     * <p>Multipart, one file per request. The declared content type is checked
     * against an allow-list and the stored key is generated — see
     * {@code LocalMediaStorage}; nothing the client sends becomes part of a path.
     */
    @PostMapping(value = "/{albumId}/media", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "Upload a photo or video into an album")
    public ResponseEntity<ApiResponse<GalleryService.MediaResponse>> addMedia(
            @PathVariable Long albumId,
            @RequestPart("file") MultipartFile file,
            @RequestPart(value = "title", required = false) String title,
            @RequestPart(value = "description", required = false) String description,
            @AuthenticationPrincipal AuthenticatedUser principal) throws IOException {

        if (file.isEmpty()) {
            throw com.schoolsaavy.common.exception.ApiExceptions.Validation.of(
                    "file", "The file field is required.");
        }

        MediaStorage.StoredFile stored;
        try (var stream = file.getInputStream()) {
            stored = gallery.store(albumId, file.getOriginalFilename(),
                    file.getContentType(), file.getSize(), stream);
        }

        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(
                gallery.addMedia(albumId, stored, title, description, principal.userId()),
                "Media uploaded successfully"));
    }

    @DeleteMapping("/{albumId}/media/{mediaId}")
    @Operation(summary = "Delete one item from an album")
    public ResponseEntity<ApiResponse<Object>> deleteMedia(
            @PathVariable Long albumId, @PathVariable Long mediaId) {

        gallery.deleteMedia(albumId, mediaId);
        return ResponseEntity.ok(ApiResponse.success(null, "Media deleted successfully"));
    }
}
