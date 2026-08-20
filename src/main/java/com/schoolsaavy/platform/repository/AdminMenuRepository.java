package com.schoolsaavy.platform.repository;

import com.schoolsaavy.platform.domain.AdminMenu;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

/**
 * {@code admin_menus}. Note the id type is {@link String}, not {@code Long}.
 */
public interface AdminMenuRepository extends JpaRepository<AdminMenu, String> {

    Optional<AdminMenu> findByCode(String code);

    boolean existsByCode(String code);

    /** Active menus, flat, in {@code sort_order}. */
    List<AdminMenu> findByActiveTrueOrderBySortOrderAsc();

    List<AdminMenu> findByActiveTrueAndTypeOrderBySortOrderAsc(AdminMenu.Type type);

    /** Root-level active menus — {@code rootMenus()} scope. */
    @Query("""
           select m from AdminMenu m
           where m.parent is null and m.active = true
           order by m.sortOrder asc
           """)
    List<AdminMenu> findActiveRoots();

    /** Root-level active GROUPs — {@code groups()->rootMenus()}. */
    @Query("""
           select m from AdminMenu m
           where m.parent is null and m.active = true
             and m.type = com.schoolsaavy.platform.domain.AdminMenu.Type.GROUP
           order by m.sortOrder asc
           """)
    List<AdminMenu> findActiveRootGroups();

    /**
     * Every menu, active or not, ordered so the whole tree can be assembled in a
     * single query rather than one per level.
     *
     * <p>The source lazily walks {@code allChildren} recursively, which issues a
     * query per node. The tree is small and bounded, so loading it wholesale and
     * linking in memory is both simpler and cheaper.
     */
    @Query("select m from AdminMenu m order by m.sortOrder asc")
    List<AdminMenu> findAllOrdered();

    /** Direct children of a node, active only — the {@code /children} endpoint. */
    @Query("""
           select m from AdminMenu m
           where m.parent.id = :parentId and m.active = true
           order by m.sortOrder asc
           """)
    List<AdminMenu> findActiveChildren(@Param("parentId") String parentId);

    /** All direct children regardless of status, used by the recursive delete. */
    List<AdminMenu> findByParentIdOrderBySortOrderAsc(String parentId);

    /** Backs {@code searchMenus()} — a LIKE over name and code. */
    @Query("""
           select m from AdminMenu m
           where m.active = true
             and (lower(m.name) like lower(concat('%', :query, '%'))
               or lower(m.code) like lower(concat('%', :query, '%')))
           order by m.sortOrder asc
           """)
    List<AdminMenu> search(@Param("query") String query);

    /** Highest sort_order among a node's siblings, for auto-assigning the next one. */
    @Query("""
           select coalesce(max(m.sortOrder), 0) from AdminMenu m
           where (:parentId is null and m.parent is null) or m.parent.id = :parentId
           """)
    int maxSortOrderForParent(@Param("parentId") String parentId);

    @Modifying
    @Query("update AdminMenu m set m.sortOrder = :sortOrder where m.id = :id")
    int updateSortOrder(@Param("id") String id, @Param("sortOrder") int sortOrder);
}
