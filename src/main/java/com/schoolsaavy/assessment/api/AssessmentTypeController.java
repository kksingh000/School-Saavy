package com.schoolsaavy.assessment.api;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.fasterxml.jackson.databind.JsonNode;
import com.schoolsaavy.assessment.domain.AssessmentType;
import com.schoolsaavy.assessment.repository.AssessmentTypeRepository;
import com.schoolsaavy.common.exception.ApiExceptions;
import com.schoolsaavy.common.tenancy.TenantContext;
import com.schoolsaavy.common.web.ApiResponse;
import com.schoolsaavy.identity.repository.SchoolRepository;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;

/**
 * {@code /api/assessment-types/*} — a school's own assessment categories.
 *
 * <p>Small enough that the persistence logic lives here rather than in a separate
 * service; there is no behaviour beyond CRUD and two filtered lists.
 */
@RestController
@RequestMapping("/api/assessment-types")
@Tag(name = "Assessment types")
public class AssessmentTypeController {

    private final AssessmentTypeRepository repository;
    private final SchoolRepository schoolRepository;

    public AssessmentTypeController(AssessmentTypeRepository repository,
                                    SchoolRepository schoolRepository) {
        this.repository = repository;
        this.schoolRepository = schoolRepository;
    }

    @JsonPropertyOrder({"id", "school_id", "name", "display_name", "description", "frequency",
            "weightage_percentage", "sort_order", "is_active", "is_gradebook_component",
            "settings", "created_at", "updated_at"})
    public record TypeResponse(
            @JsonProperty("id") Long id,
            @JsonProperty("school_id") Long schoolId,
            @JsonProperty("name") String name,
            @JsonProperty("display_name") String displayName,
            @JsonProperty("description") String description,
            @JsonProperty("frequency") String frequency,
            @JsonProperty("weightage_percentage") int weightagePercentage,
            @JsonProperty("sort_order") int sortOrder,
            @JsonProperty("is_active") boolean active,
            @JsonProperty("is_gradebook_component") boolean gradebookComponent,
            @JsonProperty("settings") JsonNode settings,
            @JsonProperty("created_at") Instant createdAt,
            @JsonProperty("updated_at") Instant updatedAt
    ) {}

    @GetMapping
    @Operation(summary = "All assessment types for the caller's school")
    @Transactional(readOnly = true)
    public ResponseEntity<?> index() {
        Long schoolId = TenantContext.requireSchoolId();
        return ResponseEntity.ok(ApiResponse.success(
                map(repository.findBySchoolIdOrderBySortOrderAscNameAsc(schoolId)),
                "Assessment types retrieved successfully"));
    }

    @GetMapping("/active")
    @Operation(summary = "Active assessment types only")
    @Transactional(readOnly = true)
    public ResponseEntity<?> active() {
        Long schoolId = TenantContext.requireSchoolId();
        return ResponseEntity.ok(ApiResponse.success(
                map(repository.findBySchoolIdAndActiveTrueOrderBySortOrderAscNameAsc(schoolId)),
                "Assessment types retrieved successfully"));
    }

    @GetMapping("/gradebook")
    @Operation(summary = "Types that contribute to the final grade")
    @Transactional(readOnly = true)
    public ResponseEntity<?> gradebookComponents() {
        Long schoolId = TenantContext.requireSchoolId();
        return ResponseEntity.ok(ApiResponse.success(
                map(repository
                        .findBySchoolIdAndActiveTrueAndGradebookComponentTrueOrderBySortOrderAsc(schoolId)),
                "Gradebook components retrieved successfully"));
    }

    @GetMapping("/{id}")
    @Operation(summary = "A single assessment type")
    @Transactional(readOnly = true)
    public ResponseEntity<?> show(@PathVariable Long id) {
        return ResponseEntity.ok(ApiResponse.success(
                toResponse(load(id)), "Assessment type retrieved successfully"));
    }

    @PostMapping
    @Operation(summary = "Create an assessment type")
    @Transactional
    public ResponseEntity<?> store(@Valid @RequestBody TypeRequest request) {
        Long schoolId = TenantContext.requireSchoolId();

        if (repository.existsByName(schoolId, request.name(), null)) {
            throw ApiExceptions.Validation.of("name", "The name has already been taken.");
        }

        AssessmentType type = new AssessmentType();
        type.setSchool(schoolRepository.findById(schoolId)
                .orElseThrow(() -> new ApiExceptions.ResourceNotFound("School not found")));
        apply(type, request);

        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(
                toResponse(repository.save(type)), "Assessment type created successfully"));
    }

    @PutMapping("/{id}")
    @Operation(summary = "Update an assessment type")
    @Transactional
    public ResponseEntity<?> update(@PathVariable Long id, @RequestBody TypeRequest request) {
        AssessmentType type = load(id);

        if (request.name() != null && !request.name().equals(type.getName())
                && repository.existsByName(type.getSchool().getId(), request.name(), id)) {
            throw ApiExceptions.Validation.of("name", "The name has already been taken.");
        }
        apply(type, request);

        return ResponseEntity.ok(ApiResponse.success(
                toResponse(repository.save(type)), "Assessment type updated successfully"));
    }

    /**
     * Deletes a type, refusing while assessments still reference it.
     *
     * <p>The FK is {@code ON DELETE CASCADE}, so without this guard removing a type
     * would silently delete every assessment filed under it — and their results.
     */
    @DeleteMapping("/{id}")
    @Operation(summary = "Delete an assessment type")
    @Transactional
    public ResponseEntity<?> destroy(@PathVariable Long id) {
        AssessmentType type = load(id);

        if (repository.hasAssessments(id)) {
            throw new ApiExceptions.BusinessRule(
                    "Cannot delete this assessment type while assessments are using it.");
        }

        repository.delete(type);
        return ResponseEntity.ok(ApiResponse.message("Assessment type deleted successfully"));
    }

    @PatchMapping("/{id}/toggle-status")
    @Operation(summary = "Flip a type's active flag")
    @Transactional
    public ResponseEntity<?> toggleStatus(@PathVariable Long id) {
        AssessmentType type = load(id);
        type.setActive(!type.isActive());
        return ResponseEntity.ok(ApiResponse.success(
                toResponse(repository.save(type)), "Assessment type status updated successfully"));
    }

    // -------------------------------------------------------------------------

    private AssessmentType load(Long id) {
        Long schoolId = TenantContext.requireSchoolId();
        return repository.findByIdAndSchoolId(id, schoolId)
                .orElseThrow(() -> new ApiExceptions.ResourceNotFound(
                        "App\\Models\\AssessmentType", id));
    }

    private static void apply(AssessmentType type, TypeRequest r) {
        if (r.name() != null) {
            type.setName(r.name());
        }
        if (r.displayName() != null) {
            type.setDisplayName(r.displayName());
        }
        if (r.description() != null) {
            type.setDescription(r.description());
        }
        if (r.frequency() != null) {
            type.setFrequency(r.frequency());
        }
        if (r.weightagePercentage() != null) {
            type.setWeightagePercentage(r.weightagePercentage());
        }
        if (r.sortOrder() != null) {
            type.setSortOrder(r.sortOrder());
        }
        if (r.active() != null) {
            type.setActive(r.active());
        }
        if (r.gradebookComponent() != null) {
            type.setGradebookComponent(r.gradebookComponent());
        }
        if (r.settings() != null) {
            type.setSettings(r.settings());
        }
    }

    private static List<TypeResponse> map(List<AssessmentType> types) {
        return types.stream().map(AssessmentTypeController::toResponse).toList();
    }

    private static TypeResponse toResponse(AssessmentType t) {
        return new TypeResponse(
                t.getId(), t.getSchool().getId(), t.getName(), t.getDisplayName(),
                t.getDescription(), t.getFrequency(), t.getWeightagePercentage(),
                t.getSortOrder(), t.isActive(), t.isGradebookComponent(), t.getSettings(),
                t.getCreatedAt(), t.getUpdatedAt());
    }

    public record TypeRequest(
            @NotBlank(message = "The name field is required.")
            @Size(max = 255) @JsonProperty("name") String name,

            @NotBlank(message = "The display name field is required.")
            @Size(max = 255) @JsonProperty("display_name") String displayName,

            @JsonProperty("description") String description,

            @NotBlank(message = "The frequency field is required.")
            @Size(max = 255) @JsonProperty("frequency") String frequency,

            @Min(value = 0, message = "The weightage percentage field must be at least 0.")
            @Max(value = 100, message = "The weightage percentage field must not be greater than 100.")
            @JsonProperty("weightage_percentage") Integer weightagePercentage,

            @Min(0) @JsonProperty("sort_order") Integer sortOrder,
            @JsonProperty("is_active") Boolean active,
            @JsonProperty("is_gradebook_component") Boolean gradebookComponent,
            @JsonProperty("settings") JsonNode settings
    ) {}
}
