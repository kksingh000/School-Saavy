package com.schoolsaavy.monitoring.service;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * Switches governing camera access enforcement.
 *
 * <p>Both defaults reproduce the source exactly, so deploying this migration
 * changes nothing about who can watch what. They exist because the source's
 * behaviour has two gaps worth being able to close deliberately — see
 * {@link CameraAccessRules} for A39 and A40.
 *
 * @param requirePermissionForRestricted when {@code true}, a {@code restricted}
 *        camera requires an approved, in-window {@code camera_permissions} row.
 *        <b>Default {@code false}</b>, matching the source, which never consults
 *        that table. Turning this on will deny every parent who has no permission
 *        row — check the table is populated first.
 * @param denyUnassignedCameras when {@code true}, a camera with no {@code room_id}
 *        is refused rather than allowed to every parent in the school.
 *        <b>Default {@code true} — this deviates from the source</b>, see D-066.
 *        An unassigned camera never appears in any parent-facing listing, so
 *        closing it affects only a caller that already knew the id.
 * @param sessionTimeout how long a viewing session may stay open before the sweep
 *        closes it. The source never closes abandoned sessions, leaving rows with
 *        a null {@code access_end_time} forever (A41).
 */
@ConfigurationProperties(prefix = "monitoring.camera-access")
public record CameraAccessProperties(
        @DefaultValue("false") boolean requirePermissionForRestricted,
        @DefaultValue("true") boolean denyUnassignedCameras,
        @DefaultValue("4h") Duration sessionTimeout
) {
}
