package com.schoolsaavy.monitoring.service;

import com.schoolsaavy.monitoring.domain.PrivacyLevel;
import com.schoolsaavy.monitoring.service.CameraAccessRules.Outcome;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pins who may watch live video of children.
 *
 * <p>This is the highest-consequence authorisation decision in the application, so
 * every branch is covered — including the two the source gets wrong (A39, A40),
 * which are asserted in both their preserved and their enforced forms.
 */
class CameraAccessRulesTest {

    private static final long SCHOOL = 7L;
    private static final long OTHER_SCHOOL = 8L;
    private static final long ROOM = 42L;
    private static final LocalDateTime NOW = LocalDateTime.parse("2026-08-19T10:00:00");

    /** Source defaults: no permission enforcement, unassigned cameras allowed. */
    private static Outcome sourceBehaviour(CameraAccessRules.Request request) {
        return CameraAccessRules.decide(request, false, false);
    }

    private static Outcome enforced(CameraAccessRules.Request request) {
        return CameraAccessRules.decide(request, true, true);
    }

    private static CameraAccessRules.Request request(Long cameraSchool, Long roomId,
                                                     PrivacyLevel privacy, boolean streamable,
                                                     List<Long> childClasses,
                                                     boolean hasPermission) {
        return new CameraAccessRules.Request(
                cameraSchool, SCHOOL, roomId, privacy, streamable, childClasses, hasPermission, NOW);
    }

    @Nested
    @DisplayName("Absolute refusals")
    class Refusals {

        @Test
        @DisplayName("a camera in another school is refused before anything else is checked")
        void wrongSchool() {
            var outcome = sourceBehaviour(request(
                    OTHER_SCHOOL, ROOM, PrivacyLevel.PUBLIC, true, List.of(ROOM), true));

            assertThat(outcome).isEqualTo(Outcome.DENIED_WRONG_SCHOOL);
            assertThat(outcome.isAllowed()).isFalse();
        }

        @Test
        @DisplayName("an offline or deleted camera is refused")
        void notStreamable() {
            assertThat(sourceBehaviour(request(
                    SCHOOL, ROOM, PrivacyLevel.PUBLIC, false, List.of(ROOM), true)))
                    .isEqualTo(Outcome.DENIED_CAMERA_UNAVAILABLE);
        }

        @Test
        @DisplayName("a private camera is refused even with an approved permission")
        void privateCamera() {
            assertThat(sourceBehaviour(request(
                    SCHOOL, ROOM, PrivacyLevel.PRIVATE, true, List.of(ROOM), true)))
                    .isEqualTo(Outcome.DENIED_PRIVACY_LEVEL);
        }

        @Test
        @DisplayName("a disabled camera is refused even with an approved permission")
        void disabledCamera() {
            assertThat(sourceBehaviour(request(
                    SCHOOL, ROOM, PrivacyLevel.DISABLED, true, List.of(ROOM), true)))
                    .isEqualTo(Outcome.DENIED_PRIVACY_LEVEL);
        }

        @Test
        @DisplayName("a parent with no child in the camera's room is refused")
        void noEnrolledChild() {
            assertThat(sourceBehaviour(request(
                    SCHOOL, ROOM, PrivacyLevel.PUBLIC, true, List.of(99L), false)))
                    .isEqualTo(Outcome.DENIED_NO_ENROLLED_CHILD);
        }

        @Test
        @DisplayName("a parent with no enrolled children at all is refused")
        void noChildren() {
            assertThat(sourceBehaviour(request(
                    SCHOOL, ROOM, PrivacyLevel.PUBLIC, true, List.of(), false)))
                    .isEqualTo(Outcome.DENIED_NO_ENROLLED_CHILD);
        }

        @Test
        @DisplayName("a null class list is refused rather than throwing")
        void nullClassList() {
            assertThat(sourceBehaviour(request(
                    SCHOOL, ROOM, PrivacyLevel.PUBLIC, true, null, false)))
                    .isEqualTo(Outcome.DENIED_NO_ENROLLED_CHILD);
        }
    }

    @Nested
    @DisplayName("Grants")
    class Grants {

        @Test
        @DisplayName("a child enrolled in the camera's room grants access")
        void classEnrolment() {
            assertThat(sourceBehaviour(request(
                    SCHOOL, ROOM, PrivacyLevel.PUBLIC, true, List.of(ROOM), false)))
                    .isEqualTo(Outcome.ALLOWED_BY_CLASS_ENROLMENT);
        }

        @Test
        @DisplayName("an approved permission grants access without class enrolment")
        void permissionAlone() {
            assertThat(sourceBehaviour(request(
                    SCHOOL, ROOM, PrivacyLevel.RESTRICTED, true, List.of(99L), true)))
                    .isEqualTo(Outcome.ALLOWED_BY_PERMISSION);
        }

        @Test
        @DisplayName("one child among several matching is enough")
        void oneOfSeveralChildren() {
            assertThat(sourceBehaviour(request(
                    SCHOOL, ROOM, PrivacyLevel.PUBLIC, true, List.of(11L, ROOM, 33L), false)))
                    .isEqualTo(Outcome.ALLOWED_BY_CLASS_ENROLMENT);
        }
    }

    @Nested
    @DisplayName("A39 — camera_permissions does not gate access in the source")
    class PermissionGap {

        @Test
        @DisplayName("preserved: a restricted camera opens on class enrolment alone")
        void restrictedOpenByDefault() {
            var outcome = sourceBehaviour(request(
                    SCHOOL, ROOM, PrivacyLevel.RESTRICTED, true, List.of(ROOM), false));

            // No permission row exists, yet access is granted — the source never
            // consults camera_permissions.
            assertThat(outcome).isEqualTo(Outcome.ALLOWED_BY_CLASS_ENROLMENT);
            assertThat(outcome.isAllowed()).isTrue();
        }

        @Test
        @DisplayName("enforced: the same request is refused for want of a permission")
        void restrictedClosedWhenEnforced() {
            assertThat(enforced(request(
                    SCHOOL, ROOM, PrivacyLevel.RESTRICTED, true, List.of(ROOM), false)))
                    .isEqualTo(Outcome.DENIED_NO_PERMISSION);
        }

        @Test
        @DisplayName("enforced: a restricted camera opens with a permission")
        void restrictedOpensWithPermission() {
            assertThat(enforced(request(
                    SCHOOL, ROOM, PrivacyLevel.RESTRICTED, true, List.of(ROOM), true)))
                    .isEqualTo(Outcome.ALLOWED_BY_PERMISSION);
        }

        @Test
        @DisplayName("enforcement does not affect public cameras")
        void publicUnaffected() {
            assertThat(enforced(request(
                    SCHOOL, ROOM, PrivacyLevel.PUBLIC, true, List.of(ROOM), false)))
                    .isEqualTo(Outcome.ALLOWED_BY_CLASS_ENROLMENT);
        }
    }

    @Nested
    @DisplayName("A40 — an unassigned camera is open to every parent")
    class UnassignedCamera {

        @Test
        @DisplayName("preserved: no room means any parent may watch")
        void openByDefault() {
            var outcome = sourceBehaviour(request(
                    SCHOOL, null, PrivacyLevel.RESTRICTED, true, List.of(99L), false));

            // The child is in class 99, the camera belongs to no class, and access
            // is granted anyway — "might be a common area camera".
            assertThat(outcome).isEqualTo(Outcome.ALLOWED_UNASSIGNED_CAMERA);
        }

        @Test
        @DisplayName("enforced: no room means refused")
        void closedWhenEnforced() {
            assertThat(enforced(request(
                    SCHOOL, null, PrivacyLevel.PUBLIC, true, List.of(99L), false)))
                    .isEqualTo(Outcome.DENIED_UNASSIGNED_CAMERA);
        }

        @Test
        @DisplayName("an unassigned camera is still refused if private")
        void stillRespectsPrivacy() {
            assertThat(sourceBehaviour(request(
                    SCHOOL, null, PrivacyLevel.PRIVATE, true, List.of(99L), false)))
                    .isEqualTo(Outcome.DENIED_PRIVACY_LEVEL);
        }

        @Test
        @DisplayName("an unassigned camera is still refused if in another school")
        void stillRespectsTenancy() {
            assertThat(sourceBehaviour(request(
                    OTHER_SCHOOL, null, PrivacyLevel.PUBLIC, true, List.of(99L), false)))
                    .isEqualTo(Outcome.DENIED_WRONG_SCHOOL);
        }
    }

    @Nested
    @DisplayName("The listing uses a different rule than the access check")
    class Listing {

        @Test
        @DisplayName("an unassigned camera never appears in the list")
        void unassignedHidden() {
            // The listing filters room_id IN (childClasses), excluding nulls —
            // while the access check allows them. So the camera is invisible but
            // streamable to anyone who knows its id. Part of A40.
            assertThat(CameraAccessRules.appearsInListing(
                    null, PrivacyLevel.PUBLIC, true, Set.of(ROOM))).isFalse();

            assertThat(sourceBehaviour(request(
                    SCHOOL, null, PrivacyLevel.PUBLIC, true, List.of(ROOM), false)).isAllowed())
                    .as("visible in neither list nor denial — the inconsistency is the finding")
                    .isTrue();
        }

        @Test
        @DisplayName("a camera in a child's class appears")
        void assignedShown() {
            assertThat(CameraAccessRules.appearsInListing(
                    ROOM, PrivacyLevel.RESTRICTED, true, Set.of(ROOM))).isTrue();
        }

        @Test
        @DisplayName("a private camera never appears")
        void privateHidden() {
            assertThat(CameraAccessRules.appearsInListing(
                    ROOM, PrivacyLevel.PRIVATE, true, Set.of(ROOM))).isFalse();
        }

        @Test
        @DisplayName("an offline camera never appears")
        void offlineHidden() {
            assertThat(CameraAccessRules.appearsInListing(
                    ROOM, PrivacyLevel.PUBLIC, false, Set.of(ROOM))).isFalse();
        }
    }
}
