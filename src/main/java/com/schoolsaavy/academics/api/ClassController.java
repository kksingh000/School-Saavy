package com.schoolsaavy.academics.api;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.schoolsaavy.academics.service.ClassService;
import com.schoolsaavy.common.security.AuthenticatedUser;
import com.schoolsaavy.common.web.ApiResponse;
import com.schoolsaavy.common.web.LaravelPage;
import com.schoolsaavy.common.web.cache.ApiCache;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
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
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * {@code /api/classes/*}.
 *
 * <p>Cache TTLs mirror the {@code api.cache} middleware parameters on the PHP
 * route group: 300s for user-specific views, 600s for school-wide reference data.
 * The {@code classes} tag lets writes evict those entries — which the source
 * intended but never achieved (D-007).
 */
@RestController
@RequestMapping("/api/classes")
@Tag(name = "Classes")
public class ClassController {

    private final ClassService classService;

    public ClassController(ClassService classService) {
        this.classService = classService;
    }

    @GetMapping
    @ApiCache(ttlSeconds = 300, varyBySchool = true, varyByUser = true, tags = {"classes"})
    @Operation(summary = "Classes for the caller's school")
    public ResponseEntity<?> index(
            @RequestParam(value = "page", defaultValue = "1") int page,
            @RequestParam(value = "per_page", defaultValue = "15") int perPage,
            HttpServletRequest request) {

        var results = classService.list(Math.max(page - 1, 0), Math.max(perPage, 1));

        return ResponseEntity.ok(ApiResponse.success(
                LaravelPage.from(results, requestUrl(request), queryParams(request)),
                "Classes retrieved successfully"));
    }

    @GetMapping("/teachers-classes")
    @ApiCache(ttlSeconds = 300, varyBySchool = true, varyByUser = true, tags = {"classes"})
    @Operation(summary = "Classes where the caller is the form teacher")
    public ResponseEntity<?> myClasses(@AuthenticationPrincipal AuthenticatedUser principal) {
        return ResponseEntity.ok(ApiResponse.success(
                classService.myClasses(principal.userId()), "Classes retrieved successfully"));
    }

    @GetMapping("/my-classes-simple")
    @ApiCache(ttlSeconds = 300, varyBySchool = true, varyByUser = true, tags = {"classes"})
    @Operation(summary = "The caller's classes, trimmed for dropdowns")
    public ResponseEntity<?> myClassesSimple(@AuthenticationPrincipal AuthenticatedUser principal) {
        var classes = classService.myClasses(principal.userId()).stream()
                .map(c -> new ClassService.SimpleClassResponse(
                        c.id(), c.name(), c.section(), c.displayName(), c.gradeLevel()))
                .toList();

        return ResponseEntity.ok(ApiResponse.success(classes, "Classes retrieved successfully"));
    }

    @GetMapping("/simple")
    @ApiCache(ttlSeconds = 600, varyBySchool = true, varyByUser = false, tags = {"classes"})
    @Operation(summary = "All active classes, trimmed for dropdowns")
    public ResponseEntity<?> simple() {
        return ResponseEntity.ok(ApiResponse.success(
                classService.simple(), "Classes retrieved successfully"));
    }

    @GetMapping("/promotion-mappings")
    @ApiCache(ttlSeconds = 600, varyBySchool = true, varyByUser = false, tags = {"classes"})
    @Operation(summary = "Classes with their default promotion targets")
    public ResponseEntity<?> withPromotionMappings() {
        return ResponseEntity.ok(ApiResponse.success(
                classService.simple(), "Promotion mappings retrieved successfully"));
    }

    @GetMapping("/teacher/{teacherId}")
    @ApiCache(ttlSeconds = 600, varyBySchool = true, varyByUser = false, tags = {"classes"})
    @Operation(summary = "Classes for a given teacher")
    public ResponseEntity<?> byTeacher(@PathVariable Long teacherId) {
        return ResponseEntity.ok(ApiResponse.success(
                classService.byTeacher(teacherId), "Classes retrieved successfully"));
    }

    @GetMapping("/{id}")
    @ApiCache(ttlSeconds = 600, varyBySchool = true, varyByUser = false, tags = {"classes"})
    @Operation(summary = "A single class")
    public ResponseEntity<?> show(@PathVariable Long id) {
        return ResponseEntity.ok(ApiResponse.success(
                classService.get(id), "Class retrieved successfully"));
    }

    @GetMapping("/{id}/students")
    @ApiCache(ttlSeconds = 600, varyBySchool = true, varyByUser = false, tags = {"classes"})
    @Operation(summary = "Students actively enrolled in a class, by roll number")
    public ResponseEntity<?> students(@PathVariable Long id) {
        return ResponseEntity.ok(ApiResponse.success(
                classService.students(id), "Students retrieved successfully"));
    }

    @GetMapping("/{id}/subjects")
    @ApiCache(ttlSeconds = 600, varyBySchool = true, varyByUser = false, tags = {"classes"})
    @Operation(summary = "Subjects assigned to a class")
    public ResponseEntity<?> subjects(@PathVariable Long id) {
        return ResponseEntity.ok(ApiResponse.success(
                classService.subjects(id), "Subjects retrieved successfully"));
    }

    @PostMapping
    @Operation(summary = "Create a class")
    public ResponseEntity<?> store(@Valid @RequestBody ClassRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(
                classService.create(request.toInput()), "Class created successfully"));
    }

    @PutMapping("/{id}")
    @Operation(summary = "Update a class")
    public ResponseEntity<?> update(@PathVariable Long id,
                                    @Valid @RequestBody ClassRequest request) {
        return ResponseEntity.ok(ApiResponse.success(
                classService.update(id, request.toInput()), "Class updated successfully"));
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Soft-delete a class")
    public ResponseEntity<?> destroy(@PathVariable Long id) {
        classService.delete(id);
        return ResponseEntity.ok(ApiResponse.message("Class deleted successfully"));
    }

    /**
     * {@code POST /api/classes/{id}/assign-students} — <b>additive</b>.
     * Existing enrolments are left alone.
     */
    @PostMapping("/{id}/assign-students")
    @Operation(summary = "Enrol students into a class (additive)")
    public ResponseEntity<?> assignStudents(@PathVariable Long id,
                                            @Valid @RequestBody AssignStudentsRequest request) {
        return ResponseEntity.ok(ApiResponse.success(
                classService.assignStudents(id, request.studentIds()),
                "Students assigned successfully"));
    }

    /**
     * {@code POST /api/classes/{id}/assign-subjects} — <b>replaces</b> the list.
     * Subjects not supplied are detached, unlike the student endpoint above.
     */
    @PostMapping("/{id}/assign-subjects")
    @Operation(summary = "Replace a class's subject list")
    public ResponseEntity<?> assignSubjects(@PathVariable Long id,
                                            @Valid @RequestBody AssignSubjectsRequest request) {
        return ResponseEntity.ok(ApiResponse.success(
                classService.assignSubjects(id, request.subjectIds()),
                "Subjects assigned successfully"));
    }

    @PutMapping("/{id}/promotion-mapping")
    @Operation(summary = "Set the class's default promotion target")
    public ResponseEntity<?> setPromotionMapping(@PathVariable Long id,
                                                 @RequestBody PromotionMappingRequest request) {
        return ResponseEntity.ok(ApiResponse.success(
                classService.setPromotionMapping(id, request.promotesToClassId()),
                "Promotion mapping updated successfully"));
    }

    // -------------------------------------------------------------------------
    // Request bodies
    // -------------------------------------------------------------------------

    public record ClassRequest(
            @NotBlank(message = "The name field is required.")
            @Size(max = 255, message = "The name field must not be greater than 255 characters.")
            @JsonProperty("name") String name,

            @Size(max = 255) @JsonProperty("section") String section,

            @NotNull(message = "The grade level field is required.")
            @Min(value = 1, message = "The grade level field must be at least 1.")
            @JsonProperty("grade_level") Integer gradeLevel,

            @Min(value = 1, message = "The capacity field must be at least 1.")
            @JsonProperty("capacity") Integer capacity,

            @JsonProperty("class_teacher_id") Long classTeacherId,
            @JsonProperty("description") String description,
            @JsonProperty("is_active") Boolean active,
            @JsonProperty("promotes_to_class_id") Long promotesToClassId
    ) {
        ClassService.ClassInput toInput() {
            return new ClassService.ClassInput(name, section, gradeLevel, capacity,
                    classTeacherId, description, active, promotesToClassId);
        }
    }

    public record AssignStudentsRequest(
            @NotEmpty(message = "The student ids field is required.")
            @JsonProperty("student_ids") List<Long> studentIds
    ) {}

    public record AssignSubjectsRequest(
            // Not @NotEmpty: an empty list is a meaningful instruction here —
            // it clears the class's subjects, since this endpoint replaces.
            @NotNull(message = "The subject ids field is required.")
            @JsonProperty("subject_ids") List<Long> subjectIds
    ) {}

    public record PromotionMappingRequest(
            @JsonProperty("promotes_to_class_id") Long promotesToClassId
    ) {}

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
