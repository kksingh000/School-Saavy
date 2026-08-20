package com.schoolsaavy.platform.api;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.schoolsaavy.common.web.ApiResponse;
import com.schoolsaavy.platform.service.SchoolSettingService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Pattern;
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
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * {@code /api/school-settings/*} — per-school configuration.
 *
 * <p><b>Route-order note.</b> {@code category/{category}} is declared before
 * {@code {key}} in the PHP route file so that {@code /school-settings/category/x}
 * is not captured as {@code key = "category"}. Spring prefers the more specific
 * pattern regardless, but the order is kept for diffability.
 */
@RestController
@RequestMapping("/api/school-settings")
@Tag(name = "School settings")
public class SchoolSettingController {

    /** The {@code type} values the validator accepts. */
    private static final String TYPE_PATTERN = "string|integer|boolean|float|json|file_url";

    private final SchoolSettingService settingService;

    public SchoolSettingController(SchoolSettingService settingService) {
        this.settingService = settingService;
    }

    @GetMapping
    @Operation(summary = "All settings for the caller's school")
    public ResponseEntity<?> index() {
        return ResponseEntity.ok(ApiResponse.success(
                settingService.listAll(), "Settings retrieved successfully"));
    }

    @PostMapping
    @Operation(summary = "Create or replace a setting")
    public ResponseEntity<?> store(@Valid @RequestBody StoreSettingRequest request) {
        var saved = settingService.put(request.key(), request.value(),
                request.type(), request.category(), request.description());
        // The source returns 201 here, unlike the other write endpoints.
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.success(saved, "Setting saved successfully"));
    }

    @PostMapping("/bulk")
    @Operation(summary = "Create or replace several settings in one call")
    public ResponseEntity<?> updateBulk(@Valid @RequestBody BulkSettingRequest request) {
        var entries = request.settings().stream()
                .map(s -> new SchoolSettingService.BulkSettingEntry(
                        s.key(), s.value(), s.type(), s.category(), s.description()))
                .toList();

        return ResponseEntity.ok(ApiResponse.success(
                settingService.putAll(entries), "Settings updated successfully"));
    }

    @GetMapping("/category/{category}")
    @Operation(summary = "Active settings in one category")
    public ResponseEntity<?> getByCategory(@PathVariable String category) {
        return ResponseEntity.ok(ApiResponse.success(
                settingService.byCategory(category), "Settings retrieved successfully"));
    }

    @GetMapping("/{key}")
    @Operation(summary = "A single setting by key")
    public ResponseEntity<?> show(@PathVariable String key) {
        return ResponseEntity.ok(ApiResponse.success(
                settingService.get(key), "Setting retrieved successfully"));
    }

    @PutMapping("/{key}")
    @Operation(summary = "Update a setting by key")
    public ResponseEntity<?> update(@PathVariable String key,
                                    @Valid @RequestBody UpdateSettingRequest request) {
        var saved = settingService.put(key, request.value(),
                request.type(), request.category(), request.description());
        return ResponseEntity.ok(ApiResponse.success(saved, "Setting updated successfully"));
    }

    @DeleteMapping("/{key}")
    @Operation(summary = "Delete a setting by key")
    public ResponseEntity<?> destroy(@PathVariable String key) {
        settingService.delete(key);
        return ResponseEntity.ok(ApiResponse.message("Setting deleted successfully"));
    }

    // -------------------------------------------------------------------------
    // Request bodies
    // -------------------------------------------------------------------------

    /**
     * {@code StoreSchoolSettingRequest}.
     *
     * <p>{@code value} is deliberately {@code Object}: the payload's shape depends
     * on {@code type}, and a JSON setting arrives as an object or array rather
     * than a scalar.
     */
    public record StoreSettingRequest(
            @NotBlank(message = "The key field is required.")
            @Size(max = 255, message = "The key field must not be greater than 255 characters.")
            @JsonProperty("key") String key,

            @JsonProperty("value") Object value,

            @Pattern(regexp = TYPE_PATTERN, message = "The selected type is invalid.")
            @JsonProperty("type") String type,

            @Size(max = 255, message = "The category field must not be greater than 255 characters.")
            @JsonProperty("category") String category,

            @Size(max = 255, message = "The description field must not be greater than 255 characters.")
            @JsonProperty("description") String description
    ) {}

    /** {@code UpdateSchoolSettingRequest} — the key comes from the path. */
    public record UpdateSettingRequest(
            @JsonProperty("value") Object value,

            @Pattern(regexp = TYPE_PATTERN, message = "The selected type is invalid.")
            @JsonProperty("type") String type,

            @JsonProperty("category") String category,
            @JsonProperty("description") String description
    ) {}

    /** {@code UpdateBulkSchoolSettingRequest}. */
    public record BulkSettingRequest(
            @NotEmpty(message = "The settings field is required.")
            @Valid
            @JsonProperty("settings") List<StoreSettingRequest> settings
    ) {}
}
