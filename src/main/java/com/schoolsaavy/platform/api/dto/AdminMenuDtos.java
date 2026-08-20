package com.schoolsaavy.platform.api.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * Payloads for {@code /api/admin/menus/*}.
 *
 * <h2>This resource is camelCase, not snake_case</h2>
 * {@code AdminMenu::formatMenuForFrontend()} emits <strong>{@code parentId}</strong>,
 * not {@code parent_id} — the only camelCase field in the whole API. The table was
 * ported from a TypeScript frontend (the migration comment says "Using string ID
 * like the TS version") and the serializer kept the JS naming.
 *
 * <p>Preserved exactly: renaming it to {@code parent_id} for consistency would
 * break the admin dashboard's navigation.
 */
public final class AdminMenuDtos {

    private AdminMenuDtos() {
    }

    /**
     * {@code formatMenuForFrontend()} output.
     *
     * <p>Two fields are <em>conditionally present</em> rather than null-valued:
     * {@code parentId} appears only for non-root nodes, and {@code children} only
     * when the node has any. That is how the PHP builds the array, and the
     * frontend distinguishes "no children" from "children not loaded".
     *
     * <p>Note the timestamps and {@code is_active} are <b>not</b> in this shape —
     * the formatter selects an explicit field list.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @JsonPropertyOrder({"id", "name", "code", "type", "icon", "path", "component",
            "meta", "sort_order", "parentId", "children"})
    public record MenuNodeResponse(
            @JsonProperty("id") String id,
            @JsonProperty("name") String name,
            @JsonProperty("code") String code,
            @JsonProperty("type") String type,
            @JsonProperty("icon") String icon,
            @JsonProperty("path") String path,
            @JsonProperty("component") String component,
            @JsonProperty("meta") JsonNode meta,
            @JsonProperty("sort_order") int sortOrder,

            // camelCase, deliberately — see the class javadoc.
            @JsonProperty("parentId") String parentId,

            @JsonProperty("children") List<MenuNodeResponse> children
    ) {}

    /** One entry of the breadcrumb trail, root-first. */
    @JsonPropertyOrder({"id", "name", "code", "path"})
    public record BreadcrumbEntry(
            @JsonProperty("id") String id,
            @JsonProperty("name") String name,
            @JsonProperty("code") String code,
            @JsonProperty("path") String path
    ) {}

    /**
     * {@code POST /api/admin/menus}.
     *
     * <p>{@code id} is required and client-supplied — this table does not generate
     * keys. Uniqueness of {@code id} and {@code code}, and the existence of
     * {@code parent_id}, are enforced in the service since Bean Validation cannot
     * reach the database.
     */
    public record CreateMenuRequest(
            @NotBlank(message = "The id field is required.")
            @JsonProperty("id") String id,

            @NotBlank(message = "The name field is required.")
            @Size(max = 255, message = "The name field must not be greater than 255 characters.")
            @JsonProperty("name") String name,

            @NotBlank(message = "The code field is required.")
            @Size(max = 255, message = "The code field must not be greater than 255 characters.")
            @JsonProperty("code") String code,

            @JsonProperty("parent_id") String parentId,

            @NotBlank(message = "The type field is required.")
            @Pattern(regexp = "GROUP|MENU|CATALOGUE", message = "The selected type is invalid.")
            @JsonProperty("type") String type,

            @Size(max = 255) @JsonProperty("icon") String icon,
            @Size(max = 255) @JsonProperty("path") String path,
            @Size(max = 255) @JsonProperty("component") String component,
            @JsonProperty("meta") JsonNode meta,

            @Min(value = 0, message = "The sort order field must be at least 0.")
            @JsonProperty("sort_order") Integer sortOrder,

            @JsonProperty("is_active") Boolean active
    ) {}

    /** {@code PUT /api/admin/menus/{id}} — every field optional. */
    public record UpdateMenuRequest(
            @Size(max = 255) @JsonProperty("name") String name,
            @Size(max = 255) @JsonProperty("code") String code,
            @JsonProperty("parent_id") String parentId,

            @Pattern(regexp = "GROUP|MENU|CATALOGUE", message = "The selected type is invalid.")
            @JsonProperty("type") String type,

            @Size(max = 255) @JsonProperty("icon") String icon,
            @Size(max = 255) @JsonProperty("path") String path,
            @Size(max = 255) @JsonProperty("component") String component,
            @JsonProperty("meta") JsonNode meta,

            @Min(0) @JsonProperty("sort_order") Integer sortOrder,
            @JsonProperty("is_active") Boolean active
    ) {}

    /** {@code POST /api/admin/menus/reorder}. */
    public record ReorderRequest(
            @NotEmpty(message = "The menu orders field is required.")
            @JsonProperty("menu_orders") List<MenuOrder> menuOrders
    ) {
        public record MenuOrder(
                @NotBlank(message = "The id field is required.")
                @JsonProperty("id") String id,

                @Min(value = 0, message = "The sort order field must be at least 0.")
                @JsonProperty("sort_order") int sortOrder
        ) {}
    }
}
