package com.schoolsaavy.platform.api;

import com.schoolsaavy.common.web.ApiResponse;
import com.schoolsaavy.platform.api.dto.ModuleDtos;
import com.schoolsaavy.platform.service.ModuleService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * {@code /api/modules/*} — feature catalogue and per-school subscriptions.
 *
 * <p><b>Route-order note.</b> The PHP route file declares the literal paths
 * ({@code pricing}, {@code school}, {@code activate-all}) <em>before</em>
 * {@code {id}}, because Laravel matches routes in declaration order and
 * {@code /modules/pricing} would otherwise bind {@code id = "pricing"}. Spring
 * resolves literal segments ahead of path variables regardless of declaration
 * order, so the ordering is not load-bearing here — but the methods are kept in
 * source order to make the two files easy to diff.
 */
@RestController
@RequestMapping("/api/modules")
@Tag(name = "Modules")
public class ModuleController {

    private final ModuleService moduleService;

    public ModuleController(ModuleService moduleService) {
        this.moduleService = moduleService;
    }

    @GetMapping("/pricing")
    @Operation(summary = "Public pricing view of the active module catalogue")
    public ResponseEntity<?> pricing() {
        return ResponseEntity.ok(ApiResponse.success(
                moduleService.pricing(), "Module pricing retrieved successfully"));
    }

    @GetMapping
    @Operation(summary = "Active modules, ordered by sort_order")
    public ResponseEntity<?> index() {
        return ResponseEntity.ok(ApiResponse.success(
                moduleService.listActive(), "Modules retrieved successfully"));
    }

    @GetMapping("/school")
    @Operation(summary = "Modules granted to the caller's school, with subscription state")
    public ResponseEntity<?> schoolModules() {
        return ResponseEntity.ok(ApiResponse.success(
                moduleService.forCurrentSchool(), "School modules retrieved successfully"));
    }

    @PostMapping("/activate-all")
    @Operation(summary = "Grant every active module to the caller's school")
    public ResponseEntity<?> activateAll(
            @Valid @RequestBody(required = false) ModuleDtos.ActivateModuleRequest request) {
        ModuleDtos.ActivateModuleRequest body = request != null
                ? request
                // All fields are optional in the source; an absent body is valid.
                : new ModuleDtos.ActivateModuleRequest(null, null, null);

        return ResponseEntity.ok(ApiResponse.success(
                moduleService.activateAll(body), "All modules activated successfully"));
    }

    @PostMapping("/{moduleId}/activate")
    @Operation(summary = "Grant one module to the caller's school")
    public ResponseEntity<?> activate(@PathVariable Long moduleId,
                                      @Valid @RequestBody ModuleDtos.ActivateModuleRequest request) {
        moduleService.activate(moduleId, request);
        return ResponseEntity.ok(ApiResponse.message("Module activated successfully"));
    }

    @PostMapping("/{moduleId}/deactivate")
    @Operation(summary = "Revoke a module from the caller's school")
    public ResponseEntity<?> deactivate(@PathVariable Long moduleId) {
        moduleService.deactivate(moduleId);
        return ResponseEntity.ok(ApiResponse.message("Module deactivated successfully"));
    }

    @GetMapping("/{id}")
    @Operation(summary = "A single module from the catalogue")
    public ResponseEntity<?> show(@PathVariable Long id) {
        return ResponseEntity.ok(ApiResponse.success(
                moduleService.get(id), "Module retrieved successfully"));
    }
}
