package com.schoolsaavy.media.api;

import com.schoolsaavy.common.security.AuthenticatedUser;
import com.schoolsaavy.common.web.ApiResponse;
import com.schoolsaavy.common.web.LaravelPage;
import com.schoolsaavy.common.web.RequestPagination;
import com.schoolsaavy.media.service.GalleryService;
import com.schoolsaavy.platform.access.RequireModule;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * {@code /api/parent/student/gallery/*} — albums a parent may see.
 *
 * <p>{@code POST} rather than {@code GET}, matching the source, which takes its
 * filters in a request body throughout the parent API. Unusual for reads, but it
 * is the published contract and clients are built against it.
 *
 * <p>Visibility is decided by the classes the parent's children are actively
 * enrolled in, and a named {@code student_id} is verified to be their child first.
 */
@RestController
@RequestMapping("/api/parent/student/gallery")
@PreAuthorize("hasRole('PARENT')")
@RequireModule("gallery-management")
@Tag(name = "Parent gallery")
public class ParentGalleryController {

    private final GalleryService gallery;

    public ParentGalleryController(GalleryService gallery) {
        this.gallery = gallery;
    }

    public record AlbumsBody(Long student_id, Integer page, Integer per_page) {

        int pageIndex() {
            return page == null || page < 1 ? 0 : page - 1;
        }

        int size() {
            return per_page == null || per_page < 1 ? 15 : per_page;
        }
    }

    public record AlbumMediaBody(Long album_id, String type, Integer page, Integer per_page) {

        int pageIndex() {
            return page == null || page < 1 ? 0 : page - 1;
        }

        int size() {
            return per_page == null || per_page < 1 ? 15 : per_page;
        }
    }

    @PostMapping("/albums")
    @Operation(summary = "Albums for the parent's children's classes")
    public ResponseEntity<ApiResponse<LaravelPage<GalleryService.AlbumResponse>>> albums(
            @RequestBody(required = false) AlbumsBody body,
            @AuthenticationPrincipal AuthenticatedUser principal,
            HttpServletRequest request) {

        AlbumsBody input = body == null ? new AlbumsBody(null, null, null) : body;

        var result = gallery.visibleToParent(
                principal.userId(), input.student_id(), input.pageIndex(), input.size());

        return ResponseEntity.ok(ApiResponse.success(
                LaravelPage.from(result, RequestPagination.requestUrl(request),
                        RequestPagination.queryParams(request)),
                "Gallery albums retrieved successfully"));
    }

    /**
     * Media inside one album.
     *
     * <p>The album is re-checked against the parent's visible set on every call —
     * knowing an album id is not authorisation to read it.
     */
    @PostMapping("/album/media")
    @Operation(summary = "Media inside an album the parent may see")
    public ResponseEntity<ApiResponse<LaravelPage<GalleryService.MediaResponse>>> albumMedia(
            @RequestBody AlbumMediaBody body,
            @AuthenticationPrincipal AuthenticatedUser principal,
            HttpServletRequest request) {

        if (body.album_id() == null) {
            throw com.schoolsaavy.common.exception.ApiExceptions.Validation.of(
                    "album_id", "The album id field is required.");
        }

        var result = gallery.mediaVisibleToParent(
                principal.userId(), body.album_id(), body.type(), body.pageIndex(), body.size());

        return ResponseEntity.ok(ApiResponse.success(
                LaravelPage.from(result, RequestPagination.requestUrl(request),
                        RequestPagination.queryParams(request)),
                "Album media retrieved successfully"));
    }
}
