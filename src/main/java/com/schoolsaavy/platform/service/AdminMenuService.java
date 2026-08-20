package com.schoolsaavy.platform.service;

import com.schoolsaavy.common.exception.ApiExceptions;
import com.schoolsaavy.platform.api.dto.AdminMenuDtos;
import com.schoolsaavy.platform.domain.AdminMenu;
import com.schoolsaavy.platform.repository.AdminMenuRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The admin navigation tree — counterpart of {@code App\Services\AdminMenuService}
 * plus the static formatters on the {@code AdminMenu} model.
 *
 * <h2>An inconsistency carried over deliberately</h2>
 * The source filters {@code is_active} differently depending on the endpoint:
 * <ul>
 *   <li>{@link #hierarchy()} filters roots by {@code active()}, but its
 *       {@code allChildren} relation has <b>no active scope</b>, so
 *       <b>inactive children still appear</b> nested under an active root;</li>
 *   <li>{@link #children(String)} <b>does</b> filter children by active.</li>
 * </ul>
 * Deactivating a menu item therefore hides it from the {@code /children} endpoint
 * but not from the main navigation tree. Preserved rather than unified — the
 * frontend may rely on either, and picking one would change what renders.
 */
@Service
public class AdminMenuService {

    /** Depth ceiling for tree walks; the schema does not prevent a parent cycle. */
    private static final int MAX_DEPTH = 64;

    private final AdminMenuRepository repository;

    public AdminMenuService(AdminMenuRepository repository) {
        this.repository = repository;
    }

    /**
     * The nested tree rendered by the admin dashboard.
     *
     * <p>Loads every row once and links parents to children in memory, rather than
     * the source's recursive {@code with('allChildren')}, which issues a query per
     * level. Same result, one round-trip.
     */
    @Transactional(readOnly = true)
    public List<AdminMenuDtos.MenuNodeResponse> hierarchy() {
        List<AdminMenu> all = repository.findAllOrdered();

        Map<String, List<AdminMenu>> byParent = new HashMap<>();
        for (AdminMenu menu : all) {
            String parentId = menu.getParent() == null ? null : menu.getParent().getId();
            byParent.computeIfAbsent(parentId, k -> new ArrayList<>()).add(menu);
        }

        // Roots are filtered by active; descendants deliberately are not.
        List<AdminMenuDtos.MenuNodeResponse> roots = new ArrayList<>();
        for (AdminMenu root : byParent.getOrDefault(null, List.of())) {
            if (root.isActive()) {
                roots.add(toNode(root, byParent, 0));
            }
        }
        return roots;
    }

    /** Flat list of active menus, no nesting. */
    @Transactional(readOnly = true)
    public List<AdminMenuDtos.MenuNodeResponse> flat() {
        return repository.findByActiveTrueOrderBySortOrderAsc().stream()
                .map(this::toLeafNode)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<AdminMenuDtos.MenuNodeResponse> byType(String type) {
        AdminMenu.Type parsed = AdminMenu.Type.parse(type)
                .orElseThrow(() -> ApiExceptions.Validation.of("type", "The selected type is invalid."));

        return repository.findByActiveTrueAndTypeOrderBySortOrderAsc(parsed).stream()
                .map(this::toLeafNode)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<AdminMenuDtos.MenuNodeResponse> rootGroups() {
        return repository.findActiveRootGroups().stream().map(this::toLeafNode).toList();
    }

    /**
     * Direct children of a node.
     *
     * <p>Returns an <b>empty list</b> for an unknown or inactive parent rather than
     * 404 — {@code getMenuChildren()} returns an empty collection in that case.
     */
    @Transactional(readOnly = true)
    public List<AdminMenuDtos.MenuNodeResponse> children(String menuId) {
        AdminMenu parent = repository.findById(menuId).orElse(null);
        if (parent == null || !parent.isActive()) {
            return List.of();
        }
        return repository.findActiveChildren(menuId).stream().map(this::toLeafNode).toList();
    }

    @Transactional(readOnly = true)
    public AdminMenuDtos.MenuNodeResponse get(String id) {
        return repository.findById(id)
                .map(this::toLeafNode)
                .orElseThrow(() -> new ApiExceptions.ResourceNotFound("Menu not found"));
    }

    /**
     * Breadcrumb from the root down to {@code menuId}.
     *
     * <p>Returns an empty list for an unknown id, matching the source. The walk is
     * depth-bounded: {@code parent_id} has no cycle constraint, and the source's
     * {@code while ($current)} loop would hang on one.
     */
    @Transactional(readOnly = true)
    public List<AdminMenuDtos.BreadcrumbEntry> breadcrumb(String menuId) {
        AdminMenu current = repository.findById(menuId).orElse(null);
        if (current == null) {
            return List.of();
        }

        List<AdminMenuDtos.BreadcrumbEntry> trail = new ArrayList<>();
        int depth = 0;
        while (current != null && depth++ < MAX_DEPTH) {
            trail.add(0, new AdminMenuDtos.BreadcrumbEntry(
                    current.getId(), current.getName(), current.getCode(), current.getPath()));
            current = current.getParent();
        }
        return trail;
    }

    @Transactional(readOnly = true)
    public List<AdminMenuDtos.MenuNodeResponse> search(String query) {
        return repository.search(query).stream().map(this::toLeafNode).toList();
    }

    /**
     * Creates a menu item.
     *
     * <p>{@code sort_order} defaults to {@code max(sibling sort_order) + 1}, so new
     * items land at the end of their level.
     */
    @Transactional
    public AdminMenuDtos.MenuNodeResponse create(AdminMenuDtos.CreateMenuRequest request) {
        if (repository.existsById(request.id())) {
            throw ApiExceptions.Validation.of("id", "The id has already been taken.");
        }
        if (repository.existsByCode(request.code())) {
            throw ApiExceptions.Validation.of("code", "The code has already been taken.");
        }

        AdminMenu menu = new AdminMenu();
        menu.setId(request.id());
        menu.setName(request.name());
        menu.setCode(request.code());
        menu.setParent(resolveParent(request.parentId()));
        menu.setType(AdminMenu.Type.fromValue(request.type()));
        menu.setIcon(request.icon());
        menu.setPath(request.path());
        menu.setComponent(request.component());
        menu.setMeta(request.meta());
        menu.setSortOrder(request.sortOrder() != null
                ? request.sortOrder()
                : repository.maxSortOrderForParent(request.parentId()) + 1);
        menu.setActive(request.active() == null || request.active());

        return toLeafNode(repository.save(menu));
    }

    /** Partial update — only fields present in the request are applied. */
    @Transactional
    public AdminMenuDtos.MenuNodeResponse update(String id, AdminMenuDtos.UpdateMenuRequest request) {
        AdminMenu menu = repository.findById(id)
                .orElseThrow(() -> new ApiExceptions.ResourceNotFound("Menu not found"));

        if (request.code() != null && !request.code().equals(menu.getCode())
                && repository.existsByCode(request.code())) {
            throw ApiExceptions.Validation.of("code", "The code has already been taken.");
        }

        if (request.name() != null) {
            menu.setName(request.name());
        }
        if (request.code() != null) {
            menu.setCode(request.code());
        }
        if (request.parentId() != null) {
            // Not in the source, but the schema does not prevent it and the
            // resulting cycle would break every tree walk.
            if (request.parentId().equals(id)) {
                throw ApiExceptions.Validation.of("parent_id", "A menu cannot be its own parent.");
            }
            menu.setParent(resolveParent(request.parentId()));
        }
        if (request.type() != null) {
            menu.setType(AdminMenu.Type.fromValue(request.type()));
        }
        if (request.icon() != null) {
            menu.setIcon(request.icon());
        }
        if (request.path() != null) {
            menu.setPath(request.path());
        }
        if (request.component() != null) {
            menu.setComponent(request.component());
        }
        if (request.meta() != null) {
            menu.setMeta(request.meta());
        }
        if (request.sortOrder() != null) {
            menu.setSortOrder(request.sortOrder());
        }
        if (request.active() != null) {
            menu.setActive(request.active());
        }

        return toLeafNode(repository.save(menu));
    }

    /**
     * Deletes a menu and its whole subtree.
     *
     * <p>{@code admin_menus.parent_id} is {@code ON DELETE CASCADE}, so the database
     * would handle this — but the source walks the tree explicitly, and doing the
     * same keeps behaviour identical if that constraint is ever relaxed.
     */
    @Transactional
    public void delete(String id) {
        AdminMenu menu = repository.findById(id)
                .orElseThrow(() -> new ApiExceptions.ResourceNotFound("Menu not found"));
        deleteRecursively(menu, 0);
    }

    private void deleteRecursively(AdminMenu menu, int depth) {
        if (depth > MAX_DEPTH) {
            throw new ApiExceptions.BusinessRule("Menu tree is deeper than expected; aborting delete.");
        }
        for (AdminMenu child : repository.findByParentIdOrderBySortOrderAsc(menu.getId())) {
            deleteRecursively(child, depth + 1);
        }
        repository.delete(menu);
    }

    /** Bulk sort-order update. */
    @Transactional
    public void reorder(List<AdminMenuDtos.ReorderRequest.MenuOrder> orders) {
        for (AdminMenuDtos.ReorderRequest.MenuOrder order : orders) {
            if (repository.updateSortOrder(order.id(), order.sortOrder()) == 0) {
                throw ApiExceptions.Validation.of(
                        "menu_orders", "The selected menu order id is invalid.");
            }
        }
    }

    @Transactional
    public AdminMenuDtos.MenuNodeResponse toggleStatus(String id) {
        AdminMenu menu = repository.findById(id)
                .orElseThrow(() -> new ApiExceptions.ResourceNotFound("Menu not found"));
        menu.setActive(!menu.isActive());
        return toLeafNode(repository.save(menu));
    }

    // -------------------------------------------------------------------------

    private AdminMenu resolveParent(String parentId) {
        if (parentId == null || parentId.isBlank()) {
            return null;
        }
        return repository.findById(parentId)
                .orElseThrow(() -> ApiExceptions.Validation.of(
                        "parent_id", "The selected parent id is invalid."));
    }

    /** Recursive node, used by {@link #hierarchy()}. */
    private AdminMenuDtos.MenuNodeResponse toNode(AdminMenu menu,
                                                  Map<String, List<AdminMenu>> byParent,
                                                  int depth) {
        List<AdminMenu> kids = depth >= MAX_DEPTH
                ? List.of()
                : byParent.getOrDefault(menu.getId(), List.of());

        // `children` is omitted entirely when empty, not emitted as [].
        List<AdminMenuDtos.MenuNodeResponse> children = kids.isEmpty()
                ? null
                : kids.stream().map(child -> toNode(child, byParent, depth + 1)).toList();

        return build(menu, children);
    }

    /** Flat node, with no {@code children} key. */
    private AdminMenuDtos.MenuNodeResponse toLeafNode(AdminMenu menu) {
        return build(menu, null);
    }

    private AdminMenuDtos.MenuNodeResponse build(AdminMenu menu,
                                                 List<AdminMenuDtos.MenuNodeResponse> children) {
        return new AdminMenuDtos.MenuNodeResponse(
                menu.getId(),
                menu.getName(),
                menu.getCode(),
                menu.getType() != null ? menu.getType().getValue() : null,
                menu.getIcon(),
                menu.getPath(),
                menu.getComponent(),
                menu.getMeta(),
                menu.getSortOrder(),
                // parentId omitted for roots, matching `if ($menu->parent_id)`.
                menu.getParent() == null ? null : menu.getParent().getId(),
                children);
    }
}
