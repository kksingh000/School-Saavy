package com.schoolsaavy.superadmin.api;

import com.schoolsaavy.common.web.ApiResponse;
import com.schoolsaavy.common.web.LaravelPage;
import com.schoolsaavy.common.web.RequestPagination;
import com.schoolsaavy.superadmin.service.SuperAdminSchoolService;
import com.schoolsaavy.superadmin.service.SuperAdminSchoolService.SchoolInput;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * {@code /api/super-admin/schools/*} — platform school and subscription
 * management.
 *
 * <p>The only controller that operates across tenants. Guarded at the class level:
 * every method requires {@code SUPER_ADMIN}, so a new endpoint added here cannot
 * accidentally be reachable by a school admin.
 *
 * <h2>A59 — a whole route file is dead</h2>
 * The source has two super-admin route files. {@code routes/superadmin.php} is
 * required by {@code api.php}; {@code routes/super-admin.php} is <b>required by
 * nothing</b>. Its routes — super-admin notification stats, delivery issues, a
 * Firebase connection test, device-token stats — have never been reachable. Not
 * ported; the ones that are useful already exist elsewhere.
 */
@RestController
@RequestMapping("/api/super-admin/schools")
@PreAuthorize("hasRole('SUPER_ADMIN')")
@Tag(name = "Super admin — schools")
public class SuperAdminSchoolController {

    private final SuperAdminSchoolService schools;

    public SuperAdminSchoolController(SuperAdminSchoolService schools) {
        this.schools = schools;
    }

    public record SchoolBody(
            @NotBlank(message = "The name field is required.")
            @Size(max = 255, message = "The name field must not be greater than 255 characters.")
            String name,

            @NotBlank(message = "The code field is required.")
            @Size(max = 50, message = "The code field must not be greater than 50 characters.")
            String code,

            @Email(message = "The email field must be a valid email address.") String email,
            String phone,
            String address,
            String status
    ) {
        SchoolInput toInput() {
            return new SchoolInput(name, code, email, phone, address, status);
        }
    }

    /** Update allows partial bodies — an operator fixing a phone number sends one field. */
    public record SchoolUpdateBody(String name, String code, String email,
                                   String phone, String address, String status) {
        SchoolInput toInput() {
            return new SchoolInput(name, code, email, phone, address, status);
        }
    }

    public record AssignModulesBody(
            @NotEmpty(message = "The module ids field is required.") List<Long> module_ids,
            LocalDate expires_at
    ) {}

    public record BulkAssignBody(
            @NotEmpty(message = "The school ids field is required.") List<Long> school_ids,
            @NotEmpty(message = "The module ids field is required.") List<Long> module_ids,
            LocalDate expires_at
    ) {}

    // --- schools -------------------------------------------------------------

    @GetMapping
    @Operation(summary = "List every school on the platform")
    public ResponseEntity<ApiResponse<LaravelPage<SuperAdminSchoolService.SchoolResponse>>> index(
            @RequestParam(required = false) String search,
            @RequestParam(required = false) String status,
            @RequestParam(name = "page", defaultValue = "1") int page,
            @RequestParam(name = "per_page", defaultValue = "15") int perPage,
            HttpServletRequest request) {

        var result = schools.list(search, status, page - 1, perPage);
        return ResponseEntity.ok(ApiResponse.success(
                LaravelPage.from(result, RequestPagination.requestUrl(request),
                        RequestPagination.queryParams(request)),
                "Schools retrieved successfully"));
    }

    /**
     * The module catalogue.
     *
     * <p>Declared before {@code /{id}} for readability; Spring prefers the literal
     * segment either way.
     */
    @GetMapping("/modules/available")
    @Operation(summary = "The full module catalogue")
    public ResponseEntity<ApiResponse<List<Map<String, Object>>>> availableModules() {
        return ResponseEntity.ok(ApiResponse.success(
                schools.availableModules(), "Available modules retrieved successfully"));
    }

    @PostMapping("/modules/bulk-assign")
    @Operation(summary = "Assign the same modules to many schools")
    public ResponseEntity<ApiResponse<Map<String, Object>>> bulkAssign(
            @Valid @RequestBody BulkAssignBody body) {

        return ResponseEntity.ok(ApiResponse.success(
                schools.bulkAssign(body.school_ids(), body.module_ids(), body.expires_at()),
                "Modules assigned successfully"));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get one school")
    public ResponseEntity<ApiResponse<SuperAdminSchoolService.SchoolResponse>> show(
            @PathVariable Long id) {
        return ResponseEntity.ok(ApiResponse.success(
                schools.get(id), "School retrieved successfully"));
    }

    @PostMapping
    @Operation(summary = "Create a school")
    public ResponseEntity<ApiResponse<SuperAdminSchoolService.SchoolResponse>> store(
            @Valid @RequestBody SchoolBody body) {

        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(
                schools.create(body.toInput()), "School created successfully"));
    }

    @PutMapping("/{id}")
    @Operation(summary = "Update a school")
    public ResponseEntity<ApiResponse<SuperAdminSchoolService.SchoolResponse>> update(
            @PathVariable Long id, @RequestBody SchoolUpdateBody body) {

        return ResponseEntity.ok(ApiResponse.success(
                schools.update(id, body.toInput()), "School updated successfully"));
    }

    /**
     * Activates or deactivates a school.
     *
     * <p>Deactivating locks every user of that school out at the status
     * interceptor — a school that has not paid stops working, with none of its data
     * touched.
     */
    @PatchMapping("/{id}/toggle-status")
    @Operation(summary = "Activate or deactivate a school")
    public ResponseEntity<ApiResponse<SuperAdminSchoolService.SchoolResponse>> toggleStatus(
            @PathVariable Long id) {

        return ResponseEntity.ok(ApiResponse.success(
                schools.toggleStatus(id), "School status updated successfully"));
    }

    /**
     * Soft-deletes a school.
     *
     * <p>Never a hard delete — students, fees and years of records hang off the row.
     */
    @DeleteMapping("/{id}")
    @Operation(summary = "Soft-delete a school")
    public ResponseEntity<ApiResponse<Object>> destroy(@PathVariable Long id) {
        schools.deactivate(id);
        return ResponseEntity.ok(ApiResponse.success(null, "School deleted successfully"));
    }

    // --- a school's modules --------------------------------------------------

    @GetMapping("/{id}/modules")
    @Operation(summary = "Modules a school is subscribed to")
    public ResponseEntity<ApiResponse<List<SuperAdminSchoolService.SchoolModuleResponse>>>
    schoolModules(@PathVariable Long id) {
        return ResponseEntity.ok(ApiResponse.success(
                schools.schoolModules(id), "School modules retrieved successfully"));
    }

    @PostMapping("/{id}/modules/assign")
    @Operation(summary = "Subscribe a school to modules")
    public ResponseEntity<ApiResponse<List<SuperAdminSchoolService.SchoolModuleResponse>>>
    assignModules(@PathVariable Long id, @Valid @RequestBody AssignModulesBody body) {

        return ResponseEntity.ok(ApiResponse.success(
                schools.assignModules(id, body.module_ids(), body.expires_at()),
                "Modules assigned successfully"));
    }

    @PostMapping("/{id}/modules/remove")
    @Operation(summary = "Unsubscribe a school from modules")
    public ResponseEntity<ApiResponse<Map<String, Object>>> removeModules(
            @PathVariable Long id, @Valid @RequestBody AssignModulesBody body) {

        int removed = schools.removeModules(id, body.module_ids());
        return ResponseEntity.ok(ApiResponse.success(
                Map.of("modules_removed", removed), "Modules removed successfully"));
    }

    @PatchMapping("/{id}/modules/{moduleId}/toggle-status")
    @Operation(summary = "Activate or deactivate one of a school's modules")
    public ResponseEntity<ApiResponse<SuperAdminSchoolService.SchoolModuleResponse>>
    toggleModuleStatus(@PathVariable Long id, @PathVariable Long moduleId) {

        return ResponseEntity.ok(ApiResponse.success(
                schools.toggleModuleStatus(id, moduleId),
                "Module status updated successfully"));
    }
}
