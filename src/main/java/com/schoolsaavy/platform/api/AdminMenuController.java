package com.schoolsaavy.platform.api;

import com.schoolsaavy.common.web.ApiResponse;
import com.schoolsaavy.platform.api.dto.AdminMenuDtos;
import com.schoolsaavy.platform.service.AdminMenuService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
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

/**
 * {@code /api/admin/menus/*} — the admin dashboard's navigation tree.
 *
 * <p><b>Route-order note.</b> The PHP file declares {@code flat}, {@code type/{type}},
 * {@code root-groups} and {@code search} before {@code {id}}, since Laravel matches
 * in declaration order. Spring prefers literal segments over path variables
 * regardless, but {@code search} is notable: in the source it is declared
 * <em>after</em> {@code {menuId}/children} and {@code {menuId}/breadcrumb} yet
 * before {@code {id}}, so ordering there is load-bearing in PHP and merely
 * cosmetic here.
 */
@RestController
@RequestMapping("/api/admin/menus")
@Tag(name = "Admin menus")
public class AdminMenuController {

    private final AdminMenuService menuService;

    public AdminMenuController(AdminMenuService menuService) {
        this.menuService = menuService;
    }

    @GetMapping
    @Operation(summary = "Full nested menu hierarchy")
    public ResponseEntity<?> index() {
        return ResponseEntity.ok(ApiResponse.success(
                menuService.hierarchy(), "Menu hierarchy retrieved successfully"));
    }

    @GetMapping("/flat")
    @Operation(summary = "All active menus as a flat list")
    public ResponseEntity<?> getAllFlat() {
        return ResponseEntity.ok(ApiResponse.success(
                menuService.flat(), "Menus retrieved successfully"));
    }

    @GetMapping("/type/{type}")
    @Operation(summary = "Active menus of one type (GROUP, MENU or CATALOGUE)")
    public ResponseEntity<?> getByType(@PathVariable String type) {
        return ResponseEntity.ok(ApiResponse.success(
                menuService.byType(type), "Menus retrieved successfully"));
    }

    @GetMapping("/root-groups")
    @Operation(summary = "Top-level groups")
    public ResponseEntity<?> getRootGroups() {
        return ResponseEntity.ok(ApiResponse.success(
                menuService.rootGroups(), "Root groups retrieved successfully"));
    }

    @GetMapping("/search")
    @Operation(summary = "Search active menus by name or code")
    public ResponseEntity<?> search(@RequestParam("query") String query) {
        return ResponseEntity.ok(ApiResponse.success(
                menuService.search(query), "Search results retrieved successfully"));
    }

    @GetMapping("/{menuId}/children")
    @Operation(summary = "Direct active children of a menu")
    public ResponseEntity<?> getChildren(@PathVariable String menuId) {
        return ResponseEntity.ok(ApiResponse.success(
                menuService.children(menuId), "Menu children retrieved successfully"));
    }

    @GetMapping("/{menuId}/breadcrumb")
    @Operation(summary = "Breadcrumb trail from the root to this menu")
    public ResponseEntity<?> getBreadcrumb(@PathVariable String menuId) {
        return ResponseEntity.ok(ApiResponse.success(
                menuService.breadcrumb(menuId), "Breadcrumb retrieved successfully"));
    }

    @PostMapping
    @Operation(summary = "Create a menu item")
    public ResponseEntity<?> store(@Valid @RequestBody AdminMenuDtos.CreateMenuRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.success(menuService.create(request), "Menu created successfully"));
    }

    @PutMapping("/{id}")
    @Operation(summary = "Update a menu item")
    public ResponseEntity<?> update(@PathVariable String id,
                                    @Valid @RequestBody AdminMenuDtos.UpdateMenuRequest request) {
        return ResponseEntity.ok(ApiResponse.success(
                menuService.update(id, request), "Menu updated successfully"));
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Delete a menu item and its whole subtree")
    public ResponseEntity<?> destroy(@PathVariable String id) {
        menuService.delete(id);
        return ResponseEntity.ok(ApiResponse.message("Menu deleted successfully"));
    }

    @PostMapping("/reorder")
    @Operation(summary = "Bulk-update sort order")
    public ResponseEntity<?> reorder(@Valid @RequestBody AdminMenuDtos.ReorderRequest request) {
        menuService.reorder(request.menuOrders());
        return ResponseEntity.ok(ApiResponse.message("Menus reordered successfully"));
    }

    @PatchMapping("/{id}/toggle-status")
    @Operation(summary = "Flip a menu item's active flag")
    public ResponseEntity<?> toggleStatus(@PathVariable String id) {
        return ResponseEntity.ok(ApiResponse.success(
                menuService.toggleStatus(id), "Menu status updated successfully"));
    }

    @GetMapping("/{id}")
    @Operation(summary = "A single menu item")
    public ResponseEntity<?> show(@PathVariable String id) {
        return ResponseEntity.ok(ApiResponse.success(
                menuService.get(id), "Menu retrieved successfully"));
    }
}
