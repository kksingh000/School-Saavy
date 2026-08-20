package com.schoolsaavy.monitoring.service;

import com.schoolsaavy.monitoring.domain.PrivacyLevel;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.Set;

/**
 * Decides whether a parent may watch a camera — the rules from
 * {@code CameraService::canParentAccessCamera()}, extracted as a pure function.
 *
 * <p>This governs live video of children. It is the highest-consequence
 * authorisation decision in the application, so it is separated from persistence
 * and exhaustively tested rather than left inline in a service that also does
 * queries and logging.
 *
 * <h2>A39 — `camera_permissions` does not actually gate access</h2>
 * The source decides purely on <b>class enrolment</b>: if a parent has a child
 * enrolled in the class the camera is assigned to, access is granted. The
 * {@code camera_permissions} table — with its request/approve/reject workflow,
 * {@code access_granted} switch and validity window — is <b>never consulted</b> by
 * {@code canParentAccessCamera}. A camera marked {@code restricted}, which by its
 * own semantics should require an approved permission, is in practice open to
 * every parent of that class.
 *
 * <h2>A40 — a camera with no room is open to every parent</h2>
 * {@code if (!$camera->room_id) { return true; }}, commented "might be a common
 * area camera". An entrance or playground camera left unassigned is therefore
 * viewable by any parent in the school, with no class check at all.
 *
 * <h2>How both are handled</h2>
 * Both are <b>preserved by default</b>, because enforcing either would immediately
 * cut off parents who can watch today — and no permission rows may exist to fall
 * back on. Each is instead governed by a flag in {@link CameraAccessProperties},
 * defaulting to the source's behaviour, so a school can turn enforcement on
 * deliberately rather than discovering the gap later.
 */
public final class CameraAccessRules {

    private CameraAccessRules() {
    }

    /**
     * Everything the decision depends on.
     *
     * @param cameraSchoolId    the camera's tenant
     * @param requesterSchoolId the school the parent's children attend
     * @param cameraRoomId      the class the camera is assigned to; null when
     *                          unassigned
     * @param childClassIds     classes the parent's children are actively enrolled
     *                          in, already narrowed to the requested child if one
     *                          was named
     * @param hasActivePermission whether an approved, in-window
     *                            {@code camera_permissions} row exists
     */
    public record Request(
            Long cameraSchoolId,
            Long requesterSchoolId,
            Long cameraRoomId,
            PrivacyLevel privacyLevel,
            boolean cameraStreamable,
            Collection<Long> childClassIds,
            boolean hasActivePermission,
            LocalDateTime at
    ) {}

    /** Why access was allowed or refused. Denial reasons are logged and audited. */
    public enum Outcome {
        ALLOWED_BY_CLASS_ENROLMENT,
        ALLOWED_BY_PERMISSION,
        ALLOWED_UNASSIGNED_CAMERA,
        DENIED_WRONG_SCHOOL,
        DENIED_CAMERA_UNAVAILABLE,
        DENIED_PRIVACY_LEVEL,
        DENIED_NO_ENROLLED_CHILD,
        DENIED_NO_PERMISSION,
        DENIED_UNASSIGNED_CAMERA;

        public boolean isAllowed() {
            return this == ALLOWED_BY_CLASS_ENROLMENT
                    || this == ALLOWED_BY_PERMISSION
                    || this == ALLOWED_UNASSIGNED_CAMERA;
        }
    }

    /**
     * Decides access.
     *
     * <p>Order matters: cheap, absolute refusals first, so a camera in another
     * school never reaches the enrolment lookup.
     *
     * @param requirePermissionForRestricted enforce {@code camera_permissions} on
     *                                       {@code restricted} cameras (A39).
     *                                       {@code false} reproduces the source.
     * @param denyUnassignedCameras          refuse cameras with no room (A40).
     *                                       {@code false} reproduces the source.
     */
    public static Outcome decide(Request request,
                                 boolean requirePermissionForRestricted,
                                 boolean denyUnassignedCameras) {

        // Tenancy first. The source checks this via `forSchool()` on the query,
        // so a camera from another school is simply not found; stated explicitly
        // here because it is the boundary that matters most.
        if (request.cameraSchoolId() == null
                || !request.cameraSchoolId().equals(request.requesterSchoolId())) {
            return Outcome.DENIED_WRONG_SCHOOL;
        }

        if (!request.cameraStreamable()) {
            return Outcome.DENIED_CAMERA_UNAVAILABLE;
        }

        // `private` and `disabled` are never parent-viewable, whatever else holds.
        if (!request.privacyLevel().allowsParentAccess()) {
            return Outcome.DENIED_PRIVACY_LEVEL;
        }

        // A39: only consulted when enforcement is switched on.
        if (requirePermissionForRestricted
                && request.privacyLevel().requiresPermission()
                && !request.hasActivePermission()) {
            return Outcome.DENIED_NO_PERMISSION;
        }

        // An explicit, approved permission is sufficient on its own — a parent
        // granted access to a specific camera does not also need a child enrolled
        // in that room.
        if (request.hasActivePermission()) {
            return Outcome.ALLOWED_BY_PERMISSION;
        }

        // A40: a camera with no room assigned.
        if (request.cameraRoomId() == null) {
            return denyUnassignedCameras
                    ? Outcome.DENIED_UNASSIGNED_CAMERA
                    : Outcome.ALLOWED_UNASSIGNED_CAMERA;
        }

        Collection<Long> classIds = request.childClassIds();
        if (classIds != null && classIds.contains(request.cameraRoomId())) {
            return Outcome.ALLOWED_BY_CLASS_ENROLMENT;
        }

        return Outcome.DENIED_NO_ENROLLED_CHILD;
    }

    /**
     * Which of a school's cameras a parent may see, given their children's classes.
     *
     * <p>Backs the accessible-cameras listing, which the source builds with a
     * different rule than its own access check: the listing filters on
     * {@code room_id IN (childClasses)}, so it <em>excludes</em> unassigned
     * cameras — while {@code canParentAccessCamera} <em>allows</em> them. A camera
     * with no room therefore never appears in the list but can still be streamed
     * if its id is known. Recorded as part of A40; the listing rule is preserved.
     */
    public static boolean appearsInListing(Long cameraRoomId,
                                           PrivacyLevel privacyLevel,
                                           boolean cameraStreamable,
                                           Set<Long> childClassIds) {
        return cameraStreamable
                && privacyLevel.allowsParentAccess()
                && cameraRoomId != null
                && childClassIds.contains(cameraRoomId);
    }
}
