package com.schoolsaavy.importing.api;

import com.schoolsaavy.common.exception.ApiExceptions;
import com.schoolsaavy.common.security.AuthenticatedUser;
import com.schoolsaavy.common.web.ApiResponse;
import com.schoolsaavy.common.web.LaravelPage;
import com.schoolsaavy.common.web.RequestPagination;
import com.schoolsaavy.importing.service.StudentImportService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * {@code /api/students/import/*} — bulk student creation from a CSV.
 *
 * <p>Seven endpoints: download a template, upload a file, list past imports, view
 * one, view its rejected rows, cancel a run, delete a record.
 *
 * <p>The upload runs synchronously and returns the finished summary, so a caller
 * knows immediately how many rows imported. A large file may take a while; the
 * import record is written before processing starts, so a client that times out
 * can still follow it through {@code GET import/{id}}.
 */
@RestController
@RequestMapping("/api/students/import")
@Tag(name = "Student import")
public class StudentImportController {

    /**
     * Upload ceiling.
     *
     * <p>A CSV of five thousand students is well under a megabyte; ten gives ample
     * headroom while refusing anything that is plainly not a student list.
     */
    private static final long MAX_UPLOAD_BYTES = 10L * 1024 * 1024;

    private final StudentImportService imports;

    public StudentImportController(StudentImportService imports) {
        this.imports = imports;
    }

    /**
     * The blank template, as a downloadable CSV.
     *
     * <p>Returned as a file rather than JSON — it is meant to be opened in a
     * spreadsheet, and asking an administrator to assemble one from a JSON array of
     * column names would be worse.
     */
    @GetMapping(value = "/template", produces = "text/csv")
    @Operation(summary = "Download the student import template")
    public ResponseEntity<byte[]> template() {
        byte[] csv = imports.template().getBytes(StandardCharsets.UTF_8);

        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"student-import-template.csv\"")
                .contentType(MediaType.parseMediaType("text/csv; charset=UTF-8"))
                .body(csv);
    }

    /**
     * Uploads and processes a file.
     *
     * <p>The content type is checked loosely: browsers and operating systems label
     * CSVs inconsistently ({@code text/csv}, {@code application/vnd.ms-excel},
     * {@code application/octet-stream}), so the extension is accepted as evidence
     * too. The parser is the real gate — a file that is not a CSV fails there with
     * a specific message.
     */
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "Upload a student CSV and import it")
    public ResponseEntity<ApiResponse<StudentImportService.ImportResponse>> upload(
            @RequestPart("file") MultipartFile file,
            @AuthenticationPrincipal AuthenticatedUser principal) throws IOException {

        if (file.isEmpty()) {
            throw ApiExceptions.Validation.of("file", "The file field is required.");
        }
        if (file.getSize() > MAX_UPLOAD_BYTES) {
            throw ApiExceptions.Validation.of("file",
                    "The file may not be greater than " + (MAX_UPLOAD_BYTES / 1_048_576)
                            + " megabytes.");
        }

        String name = file.getOriginalFilename();
        if (name == null || !name.toLowerCase(Locale.ROOT).endsWith(".csv")) {
            throw ApiExceptions.Validation.of("file", "The file must be a CSV.");
        }

        StudentImportService.ImportResponse result;
        try (var content = file.getInputStream()) {
            // The uploaded file is not retained: it holds children's names and
            // dates of birth, and the rejected rows are already kept individually
            // for anyone who needs to fix them.
            result = imports.importFile(name, file.getSize(), null, content, principal.userId());
        }

        return ResponseEntity.ok(ApiResponse.success(result, "Import completed"));
    }

    @GetMapping
    @Operation(summary = "List past imports")
    public ResponseEntity<ApiResponse<LaravelPage<StudentImportService.ImportResponse>>> index(
            @RequestParam(name = "page", defaultValue = "1") int page,
            @RequestParam(name = "per_page", defaultValue = "15") int perPage,
            HttpServletRequest request) {

        var result = imports.list(page - 1, perPage);
        return ResponseEntity.ok(ApiResponse.success(
                LaravelPage.from(result, RequestPagination.requestUrl(request),
                        RequestPagination.queryParams(request)),
                "Imports retrieved successfully"));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get an import's status and counters")
    public ResponseEntity<ApiResponse<StudentImportService.ImportResponse>> show(
            @PathVariable Long id) {

        return ResponseEntity.ok(ApiResponse.success(
                imports.get(id), "Import retrieved successfully"));
    }

    /**
     * The rows that were rejected, with their original cells and every reason.
     *
     * <p>This is what makes a failed import fixable: the administrator sees exactly
     * what they typed and exactly what was wrong with it, without reopening the
     * file.
     */
    @GetMapping("/{id}/errors")
    @Operation(summary = "Rows the import rejected, and why")
    public ResponseEntity<ApiResponse<LaravelPage<StudentImportService.ErrorResponse>>> errors(
            @PathVariable Long id,
            @RequestParam(name = "page", defaultValue = "1") int page,
            @RequestParam(name = "per_page", defaultValue = "15") int perPage,
            HttpServletRequest request) {

        var result = imports.errorsFor(id, page - 1, perPage);
        return ResponseEntity.ok(ApiResponse.success(
                LaravelPage.from(result, RequestPagination.requestUrl(request),
                        RequestPagination.queryParams(request)),
                "Import errors retrieved successfully"));
    }

    @PostMapping("/{id}/cancel")
    @Operation(summary = "Cancel a pending or stuck import")
    public ResponseEntity<ApiResponse<StudentImportService.ImportResponse>> cancel(
            @PathVariable Long id) {

        return ResponseEntity.ok(ApiResponse.success(
                imports.cancel(id), "Import cancelled successfully"));
    }

    /**
     * Deletes the import record and its error rows.
     *
     * <p>Does <b>not</b> remove the students it created — see
     * {@code StudentImportService.delete}.
     */
    @DeleteMapping("/{id}")
    @Operation(summary = "Delete an import record")
    public ResponseEntity<ApiResponse<Object>> destroy(@PathVariable Long id) {
        imports.delete(id);
        return ResponseEntity.ok(ApiResponse.success(null, "Import deleted successfully"));
    }
}
