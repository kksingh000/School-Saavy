package com.schoolsaavy.academics.api;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.schoolsaavy.academics.service.SubjectService;
import com.schoolsaavy.common.web.ApiResponse;
import com.schoolsaavy.common.web.LaravelPage;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * {@code /api/subjects/*}.
 *
 * <p>The PHP declares this with {@code Route::apiResource('subjects', ...)} and
 * then adds {@code subjects/class/{classId}} and {@code subjects/teacher/{teacherId}}
 * <em>after</em> it. In Laravel that ordering is a latent bug — {@code apiResource}
 * registers {@code subjects/{subject}} first, so {@code /subjects/class/5} could
 * bind {@code subject = "class"} — but it works in practice because the extra
 * routes have a deeper path. Spring resolves literal segments ahead of variables,
 * so the ambiguity does not arise here at all.
 */
@RestController
@RequestMapping("/api/subjects")
@Tag(name = "Subjects")
public class SubjectController {

    private final SubjectService subjectService;

    public SubjectController(SubjectService subjectService) {
        this.subjectService = subjectService;
    }

    @GetMapping
    @Operation(summary = "Subjects for the caller's school")
    public ResponseEntity<?> index(
            @RequestParam(value = "page", defaultValue = "1") int page,
            @RequestParam(value = "per_page", defaultValue = "15") int perPage,
            HttpServletRequest request) {

        var results = subjectService.list(Math.max(page - 1, 0), Math.max(perPage, 1));

        return ResponseEntity.ok(ApiResponse.success(
                LaravelPage.from(results, requestUrl(request), queryParams(request)),
                "Subjects retrieved successfully"));
    }

    @PostMapping
    @Operation(summary = "Create a subject")
    public ResponseEntity<?> store(@Valid @RequestBody SubjectRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(
                subjectService.create(request.toInput()), "Subject created successfully"));
    }

    @GetMapping("/class/{classId}")
    @Operation(summary = "Subjects assigned to a class")
    public ResponseEntity<?> getByClass(@PathVariable Long classId) {
        return ResponseEntity.ok(ApiResponse.success(
                subjectService.byClass(classId), "Subjects retrieved successfully"));
    }

    @GetMapping("/teacher/{teacherId}")
    @Operation(summary = "Subjects a teacher is timetabled to teach")
    public ResponseEntity<?> getByTeacher(@PathVariable Long teacherId) {
        return ResponseEntity.ok(ApiResponse.success(
                subjectService.byTeacher(teacherId), "Subjects retrieved successfully"));
    }

    @GetMapping("/{id}")
    @Operation(summary = "A single subject")
    public ResponseEntity<?> show(@PathVariable Long id) {
        return ResponseEntity.ok(ApiResponse.success(
                subjectService.get(id), "Subject retrieved successfully"));
    }

    @PutMapping("/{id}")
    @Operation(summary = "Update a subject")
    public ResponseEntity<?> update(@PathVariable Long id,
                                    @Valid @RequestBody SubjectRequest request) {
        return ResponseEntity.ok(ApiResponse.success(
                subjectService.update(id, request.toInput()), "Subject updated successfully"));
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Soft-delete a subject")
    public ResponseEntity<?> destroy(@PathVariable Long id) {
        subjectService.delete(id);
        return ResponseEntity.ok(ApiResponse.message("Subject deleted successfully"));
    }

    /** Body for create and update. */
    public record SubjectRequest(
            @NotBlank(message = "The name field is required.")
            @Size(max = 255, message = "The name field must not be greater than 255 characters.")
            @JsonProperty("name") String name,

            @NotBlank(message = "The code field is required.")
            @Size(max = 255, message = "The code field must not be greater than 255 characters.")
            @JsonProperty("code") String code,

            @JsonProperty("description") String description,
            @JsonProperty("is_active") Boolean active
    ) {
        SubjectService.SubjectInput toInput() {
            return new SubjectService.SubjectInput(name, code, description, active);
        }
    }

    private static String requestUrl(HttpServletRequest request) {
        StringBuffer url = request.getRequestURL();
        return url == null ? request.getRequestURI() : url.toString();
    }

    private static Map<String, String> queryParams(HttpServletRequest request) {
        Map<String, String> params = new LinkedHashMap<>();
        request.getParameterMap().forEach((key, values) -> {
            if (!"page".equals(key) && values != null && values.length > 0) {
                params.put(key, values[0]);
            }
        });
        return params;
    }
}
