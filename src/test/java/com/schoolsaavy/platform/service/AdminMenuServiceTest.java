package com.schoolsaavy.platform.service;

import com.schoolsaavy.platform.api.dto.AdminMenuDtos;
import com.schoolsaavy.platform.domain.AdminMenu;
import com.schoolsaavy.platform.repository.AdminMenuRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Covers the menu-tree assembly, which replaces the source's recursive
 * {@code with('allChildren')} eager load with a single query plus in-memory
 * linking.
 */
class AdminMenuServiceTest {

    private AdminMenuRepository repository;
    private AdminMenuService service;

    @BeforeEach
    void setUp() {
        repository = mock(AdminMenuRepository.class);
        service = new AdminMenuService(repository);
    }

    private static AdminMenu menu(String id, String code, AdminMenu parent,
                                  int sortOrder, boolean active) {
        AdminMenu m = new AdminMenu();
        m.setId(id);
        m.setName("sys.nav." + id);
        m.setCode(code);
        m.setParent(parent);
        m.setType(AdminMenu.Type.MENU);
        m.setSortOrder(sortOrder);
        m.setActive(active);
        return m;
    }

    @Nested
    @DisplayName("Hierarchy assembly")
    class Hierarchy {

        @Test
        @DisplayName("nests children under their parent, ordered by sort_order")
        void nestsChildren() {
            AdminMenu root = menu("dashboard", "DASH", null, 1, true);
            AdminMenu childB = menu("reports", "REP", root, 2, true);
            AdminMenu childA = menu("overview", "OVR", root, 1, true);

            // Repository returns rows already ordered by sort_order.
            when(repository.findAllOrdered()).thenReturn(List.of(root, childA, childB));

            List<AdminMenuDtos.MenuNodeResponse> tree = service.hierarchy();

            assertThat(tree).hasSize(1);
            assertThat(tree.get(0).id()).isEqualTo("dashboard");
            assertThat(tree.get(0).children())
                    .extracting(AdminMenuDtos.MenuNodeResponse::id)
                    .containsExactly("overview", "reports");
        }

        @Test
        @DisplayName("omits the children key entirely for a leaf, rather than emitting []")
        void leafHasNoChildrenKey() {
            when(repository.findAllOrdered())
                    .thenReturn(List.of(menu("solo", "SOLO", null, 1, true)));

            assertThat(service.hierarchy().get(0).children())
                    .as("PHP only sets 'children' when the collection is non-empty")
                    .isNull();
        }

        @Test
        @DisplayName("parentId is omitted for roots and present for children")
        void parentIdPresence() {
            AdminMenu root = menu("root", "ROOT", null, 1, true);
            AdminMenu child = menu("child", "CHILD", root, 1, true);
            when(repository.findAllOrdered()).thenReturn(List.of(root, child));

            var tree = service.hierarchy();

            assertThat(tree.get(0).parentId()).isNull();
            assertThat(tree.get(0).children().get(0).parentId()).isEqualTo("root");
        }

        @Test
        @DisplayName("inactive ROOTS are excluded from the tree")
        void inactiveRootExcluded() {
            when(repository.findAllOrdered()).thenReturn(List.of(
                    menu("visible", "V", null, 1, true),
                    menu("hidden", "H", null, 2, false)));

            assertThat(service.hierarchy())
                    .extracting(AdminMenuDtos.MenuNodeResponse::id)
                    .containsExactly("visible");
        }

        @Test
        @DisplayName("inactive CHILDREN are still included — the source's allChildren has no active scope")
        void inactiveChildIncluded() {
            AdminMenu root = menu("root", "ROOT", null, 1, true);
            AdminMenu inactiveChild = menu("hidden-child", "HC", root, 1, false);
            when(repository.findAllOrdered()).thenReturn(List.of(root, inactiveChild));

            var tree = service.hierarchy();

            // Deliberate asymmetry, preserved from the source: deactivating a menu
            // hides it from /children but NOT from the navigation tree.
            assertThat(tree.get(0).children())
                    .as("allChildren() applies no active() scope in the PHP")
                    .extracting(AdminMenuDtos.MenuNodeResponse::id)
                    .containsExactly("hidden-child");
        }

        @Test
        @DisplayName("nests to arbitrary depth")
        void deepNesting() {
            AdminMenu l1 = menu("l1", "L1", null, 1, true);
            AdminMenu l2 = menu("l2", "L2", l1, 1, true);
            AdminMenu l3 = menu("l3", "L3", l2, 1, true);
            when(repository.findAllOrdered()).thenReturn(List.of(l1, l2, l3));

            var tree = service.hierarchy();

            assertThat(tree.get(0).children().get(0).children().get(0).id()).isEqualTo("l3");
        }
    }

    @Nested
    @DisplayName("Breadcrumb")
    class Breadcrumb {

        @Test
        @DisplayName("walks parents and returns the trail root-first")
        void rootFirst() {
            AdminMenu root = menu("root", "ROOT", null, 1, true);
            AdminMenu mid = menu("mid", "MID", root, 1, true);
            AdminMenu leaf = menu("leaf", "LEAF", mid, 1, true);
            when(repository.findById("leaf")).thenReturn(java.util.Optional.of(leaf));

            assertThat(service.breadcrumb("leaf"))
                    .extracting(AdminMenuDtos.BreadcrumbEntry::id)
                    .containsExactly("root", "mid", "leaf");
        }

        @Test
        @DisplayName("returns an empty list for an unknown id rather than 404")
        void unknownIdIsEmpty() {
            when(repository.findById(anyString())).thenReturn(java.util.Optional.empty());

            assertThat(service.breadcrumb("nope")).isEmpty();
        }

        @Test
        @DisplayName("terminates on a parent cycle instead of looping forever")
        void cycleIsBounded() {
            // The schema has no cycle constraint, and the source's while-loop would
            // hang. Two nodes pointing at each other is the minimal case.
            AdminMenu a = menu("a", "A", null, 1, true);
            AdminMenu b = menu("b", "B", a, 1, true);
            a.setParent(b);
            when(repository.findById("b")).thenReturn(java.util.Optional.of(b));

            assertThat(service.breadcrumb("b"))
                    .as("depth-bounded walk must return rather than spin")
                    .isNotEmpty()
                    .hasSizeLessThanOrEqualTo(64);
        }
    }

    @Nested
    @DisplayName("Children lookup")
    class Children {

        @Test
        @DisplayName("returns empty for an unknown parent")
        void unknownParent() {
            when(repository.findById("nope")).thenReturn(java.util.Optional.empty());

            assertThat(service.children("nope")).isEmpty();
        }

        @Test
        @DisplayName("returns empty when the parent itself is inactive")
        void inactiveParent() {
            when(repository.findById("off"))
                    .thenReturn(java.util.Optional.of(menu("off", "OFF", null, 1, false)));

            assertThat(service.children("off")).isEmpty();
        }
    }
}
