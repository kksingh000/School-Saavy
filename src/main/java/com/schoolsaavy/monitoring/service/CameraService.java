package com.schoolsaavy.monitoring.service;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.schoolsaavy.academics.repository.ClassStudentRepository;
import com.schoolsaavy.common.exception.ApiExceptions;
import com.schoolsaavy.common.tenancy.TenantContext;
import com.schoolsaavy.identity.repository.ParentStudentRepository;
import com.schoolsaavy.identity.repository.StudentRepository;
import com.schoolsaavy.identity.repository.UserRepository;
import com.schoolsaavy.monitoring.domain.AccessResult;
import com.schoolsaavy.monitoring.domain.CameraAccessLog;
import com.schoolsaavy.monitoring.domain.CameraStatus;
import com.schoolsaavy.monitoring.domain.CameraType;
import com.schoolsaavy.monitoring.domain.SchoolCamera;
import com.schoolsaavy.monitoring.repository.CameraAccessLogRepository;
import com.schoolsaavy.monitoring.repository.CameraPermissionRepository;
import com.schoolsaavy.monitoring.repository.SchoolCameraRepository;
import com.schoolsaavy.monitoring.service.CameraAccessRules.Outcome;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Camera listing, access decisions and audit logging.
 *
 * <p>The decision itself lives in {@link CameraAccessRules} as a pure function;
 * this class supplies it with data and records what it decided.
 *
 * <h2>Every decision is audited</h2>
 * A denial writes a {@code denied} row just as a grant writes a {@code success}
 * one. That is the source's intent for {@code camera_access_logs} and the reason
 * the table exists: for a feature pointing cameras at children, the record of who
 * <em>tried</em> matters as much as who succeeded.
 */
@Service
public class CameraService {

    private static final Logger log = LoggerFactory.getLogger(CameraService.class);

    private final SchoolCameraRepository cameras;
    private final CameraPermissionRepository permissions;
    private final CameraAccessLogRepository accessLogs;
    private final ClassStudentRepository enrolments;
    private final ParentStudentRepository parentStudents;
    private final UserRepository users;
    private final StudentRepository students;
    private final CameraAccessProperties accessProperties;
    private final StreamTokenService streamTokens;
    private final StreamTokenProperties streamProperties;
    private final MediaServerClient mediaServer;

    public CameraService(SchoolCameraRepository cameras,
                         CameraPermissionRepository permissions,
                         CameraAccessLogRepository accessLogs,
                         ClassStudentRepository enrolments,
                         ParentStudentRepository parentStudents,
                         UserRepository users,
                         StudentRepository students,
                         CameraAccessProperties accessProperties,
                         StreamTokenService streamTokens,
                         StreamTokenProperties streamProperties,
                         MediaServerClient mediaServer) {
        this.cameras = cameras;
        this.permissions = permissions;
        this.accessLogs = accessLogs;
        this.enrolments = enrolments;
        this.parentStudents = parentStudents;
        this.users = users;
        this.students = students;
        this.accessProperties = accessProperties;
        this.streamTokens = streamTokens;
        this.streamProperties = streamProperties;
        this.mediaServer = mediaServer;
    }

    // --- response shapes -----------------------------------------------------

    /**
     * A camera as an admin sees it.
     *
     * <p>Includes {@code stream_url} and {@code rtmp_url}: an admin configuring
     * cameras needs them. The parent-facing shape below does not.
     */
    @JsonPropertyOrder({"id", "school_id", "room_id", "room_name", "camera_name", "camera_type",
            "description", "stream_url", "rtmp_url", "thumbnail_url", "status",
            "privacy_level", "installation_date", "location_description",
            "latitude", "longitude", "created_at", "updated_at"})
    public record AdminCameraResponse(
            @JsonProperty("id") Long id,
            @JsonProperty("school_id") Long schoolId,
            @JsonProperty("room_id") Long roomId,
            @JsonProperty("room_name") String roomName,
            @JsonProperty("camera_name") String cameraName,
            @JsonProperty("camera_type") String cameraType,
            @JsonProperty("description") String description,
            @JsonProperty("stream_url") String streamUrl,
            @JsonProperty("rtmp_url") String rtmpUrl,
            @JsonProperty("thumbnail_url") String thumbnailUrl,
            @JsonProperty("status") String status,
            @JsonProperty("privacy_level") String privacyLevel,
            @JsonProperty("installation_date") LocalDateTime installationDate,
            @JsonProperty("location_description") String locationDescription,
            @JsonProperty("latitude") java.math.BigDecimal latitude,
            @JsonProperty("longitude") java.math.BigDecimal longitude,
            @JsonProperty("created_at") Instant createdAt,
            @JsonProperty("updated_at") Instant updatedAt
    ) {}

    /**
     * A camera as a parent sees it.
     *
     * <p>Deliberately omits {@code stream_url} and {@code rtmp_url}. Those are
     * credentials in effect — anyone holding one can watch — and a parent gets a
     * short-lived signed URL from the streaming endpoint instead. The source
     * returns the raw URLs to parents.
     */
    @JsonPropertyOrder({"id", "camera_name", "camera_type", "description", "room_id",
            "room_name", "thumbnail_url", "status", "location_description", "is_live"})
    public record ParentCameraResponse(
            @JsonProperty("id") Long id,
            @JsonProperty("camera_name") String cameraName,
            @JsonProperty("camera_type") String cameraType,
            @JsonProperty("description") String description,
            @JsonProperty("room_id") Long roomId,
            @JsonProperty("room_name") String roomName,
            @JsonProperty("thumbnail_url") String thumbnailUrl,
            @JsonProperty("status") String status,
            @JsonProperty("location_description") String locationDescription,
            @JsonProperty("is_live") boolean live
    ) {}

    /** What a parent needs to start watching. */
    @JsonPropertyOrder({"camera_id", "stream_url", "expires_at", "valid_for_seconds",
            "access_log_id"})
    public record StreamCredentials(
            @JsonProperty("camera_id") Long cameraId,
            @JsonProperty("stream_url") String streamUrl,
            @JsonProperty("expires_at") Instant expiresAt,
            @JsonProperty("valid_for_seconds") long validForSeconds,
            @JsonProperty("access_log_id") Long accessLogId
    ) {}

    // --- admin listing -------------------------------------------------------

    @Transactional(readOnly = true)
    public Page<AdminCameraResponse> list(String status, String type, Long roomId,
                                          int page, int perPage) {
        Long schoolId = TenantContext.requireSchoolId();

        return cameras.search(
                        schoolId,
                        status == null ? null : CameraStatus.fromValue(status),
                        type == null ? null : CameraType.fromValue(type),
                        roomId,
                        PageRequest.of(page, perPage))
                .map(CameraService::toAdminResponse);
    }

    @Transactional(readOnly = true)
    public AdminCameraResponse get(Long id) {
        return toAdminResponse(load(id));
    }

    // --- parent-facing -------------------------------------------------------

    /**
     * Cameras a parent may see, by their children's active enrolments.
     *
     * <p>Reproduces the source's listing filter, which excludes cameras with no
     * room even though the access check allows them — see A40.
     */
    @Transactional(readOnly = true)
    public List<ParentCameraResponse> accessibleTo(Long parentUserId, Long studentId) {
        Long schoolId = TenantContext.requireSchoolId();
        Set<Long> classIds = childClassIds(parentUserId, schoolId, studentId);

        if (classIds.isEmpty()) {
            log.debug("Parent {} has no children with active enrolments in school {}",
                    parentUserId, schoolId);
            return List.of();
        }

        return cameras.findViewableInRooms(schoolId, classIds).stream()
                .map(this::toParentResponse)
                .toList();
    }

    /**
     * Decides whether a parent may watch, and records the attempt either way.
     *
     * @return the decision; never throws for a denial, because the denial must be
     *         logged before it is turned into a response
     */
    @Transactional
    public Outcome decideAccess(Long parentUserId, Long cameraId, Long studentId,
                                String ipAddress, String userAgent) {
        Long schoolId = TenantContext.requireSchoolId();
        LocalDateTime now = LocalDateTime.now();

        SchoolCamera camera = cameras.findByIdAndSchoolId(cameraId, schoolId).orElse(null);
        if (camera == null) {
            // Nothing to log against — the camera row is the log's foreign key.
            log.warn("Parent {} requested unknown camera {} in school {}",
                    parentUserId, cameraId, schoolId);
            return Outcome.DENIED_WRONG_SCHOOL;
        }

        Set<Long> classIds = childClassIds(parentUserId, schoolId, studentId);
        boolean hasPermission = permissions.hasActiveGrant(schoolId, cameraId, parentUserId, now);

        Outcome outcome = CameraAccessRules.decide(
                new CameraAccessRules.Request(
                        camera.getSchool().getId(), schoolId,
                        camera.getRoom() == null ? null : camera.getRoom().getId(),
                        camera.getPrivacyLevel(), camera.isStreamable(),
                        classIds, hasPermission, now),
                accessProperties.requirePermissionForRestricted(),
                accessProperties.denyUnassignedCameras());

        if (!outcome.isAllowed()) {
            recordAttempt(camera, parentUserId, studentId, ipAddress, userAgent,
                    AccessResult.DENIED, outcome.name(), now);
        }
        return outcome;
    }

    /**
     * Issues stream credentials, opening an audit session.
     *
     * <p>Callers must have already obtained an allowed {@link Outcome} from
     * {@link #decideAccess}; this method does not re-decide, and the controller is
     * the single place the two are sequenced.
     */
    @Transactional
    public StreamCredentials issueCredentials(Long parentUserId, Long cameraId, Long studentId,
                                              String ipAddress, String userAgent) {
        Long schoolId = TenantContext.requireSchoolId();
        SchoolCamera camera = load(cameraId);
        LocalDateTime now = LocalDateTime.now();

        String streamKey = streamKeyFor(camera);
        var token = streamTokens.issue(parentUserId, schoolId, cameraId, streamKey);

        CameraAccessLog session = recordAttempt(camera, parentUserId, studentId,
                ipAddress, userAgent, AccessResult.SUCCESS, null, now);

        // The token is a query parameter, but it now grants only this camera for a
        // few minutes rather than the caller's whole account (A43).
        String url = "rtmp://" + streamProperties.serverUrl() + "/live/" + streamKey
                + "?token=" + token.token();

        return new StreamCredentials(
                cameraId, url, token.expiresAt(), token.validFor().toSeconds(), session.getId());
    }

    /**
     * Whether this school could safely switch on permission enforcement (A39).
     *
     * <p>Turning {@code require-permission-for-restricted} on denies every parent
     * who holds no approved grant. If the table was never populated — which is
     * likely, since the source never reads it — that is every parent of every
     * restricted camera. This reports the exposure before anyone flips the switch.
     */
    @Transactional(readOnly = true)
    public java.util.Map<String, Object> enforcementReadiness() {
        Long schoolId = TenantContext.requireSchoolId();

        long unreachable = permissions.countRestrictedCamerasWithoutGrants(schoolId);
        long grants = permissions.countActiveGrants(schoolId);

        java.util.Map<String, Object> payload = new java.util.LinkedHashMap<>();
        payload.put("permission_enforcement_enabled",
                accessProperties.requirePermissionForRestricted());
        payload.put("unassigned_cameras_denied", accessProperties.denyUnassignedCameras());
        payload.put("active_grants", grants);
        payload.put("restricted_cameras_without_grants", unreachable);
        payload.put("safe_to_enable_enforcement", unreachable == 0);
        payload.put("note", unreachable == 0
                ? "Every restricted camera has at least one approved grant."
                : unreachable + " restricted camera(s) would become unreachable for all "
                        + "parents if permission enforcement were enabled.");
        return payload;
    }

    /**
     * Viewing statistics for one camera.
     *
     * <p>Ports {@code CameraController::getAnalytics}. Reports how much a camera is
     * watched and how often access is refused — the second number matters more: a
     * camera accumulating denials is either misconfigured or being probed.
     */
    @Transactional(readOnly = true)
    public java.util.Map<String, Object> cameraAnalytics(Long cameraId,
                                                        LocalDateTime from,
                                                        LocalDateTime to) {
        Long schoolId = TenantContext.requireSchoolId();
        SchoolCamera camera = load(cameraId);

        long successes = accessLogs.countByCameraIdAndAccessResult(cameraId, AccessResult.SUCCESS);
        long denials = accessLogs.countByCameraIdAndAccessResult(cameraId, AccessResult.DENIED);

        var totals = accessLogs.totalsFor(schoolId, from, to);

        java.util.Map<String, Object> payload = new java.util.LinkedHashMap<>();
        payload.put("camera_id", cameraId);
        payload.put("camera_name", camera.getCameraName());
        payload.put("status", camera.getStatus() == null ? null : camera.getStatus().getValue());
        payload.put("privacy_level",
                camera.getPrivacyLevel() == null ? null : camera.getPrivacyLevel().getValue());
        payload.put("is_live", mediaServer.isStreamLive(streamKeyFor(camera)));
        payload.put("successful_views", successes);
        payload.put("denied_attempts", denials);
        payload.put("total_sessions", totals.getSessions() == null ? 0 : totals.getSessions());
        payload.put("total_watch_seconds",
                totals.getTotalSeconds() == null ? 0 : totals.getTotalSeconds());
        payload.put("distinct_viewers", totals.getViewers() == null ? 0 : totals.getViewers());
        return payload;
    }

    /**
     * Viewing statistics across the school.
     *
     * <p>Ports {@code CameraController::getSystemAnalytics}.
     */
    @Transactional(readOnly = true)
    public java.util.Map<String, Object> systemAnalytics(LocalDateTime from, LocalDateTime to) {
        Long schoolId = TenantContext.requireSchoolId();

        java.util.Map<String, Object> byStatus = new java.util.LinkedHashMap<>();
        for (CameraStatus status : CameraStatus.values()) {
            byStatus.put(status.getValue(), 0L);
        }
        cameras.countByStatus(schoolId)
                .forEach(row -> byStatus.put(row.getKey().getValue(), row.getTotal()));

        var totals = accessLogs.totalsFor(schoolId, from, to);
        long sessions = totals.getSessions() == null ? 0 : totals.getSessions();
        long seconds = totals.getTotalSeconds() == null ? 0 : totals.getTotalSeconds();

        java.util.Map<String, Object> payload = new java.util.LinkedHashMap<>();
        payload.put("cameras_by_status", byStatus);
        payload.put("total_cameras",
                byStatus.values().stream().mapToLong(v -> (Long) v).sum());
        payload.put("total_sessions", sessions);
        payload.put("total_watch_seconds", seconds);
        payload.put("distinct_viewers", totals.getViewers() == null ? 0 : totals.getViewers());
        // Reported rather than left to the caller: a mean of zero over zero is a
        // division, and every consumer would have to guard it.
        payload.put("average_session_seconds", sessions == 0 ? 0 : seconds / sessions);
        return payload;
    }

    /** Closes a parent's own open session. */
    @Transactional
    public boolean endSession(Long parentUserId, Long accessLogId) {
        return accessLogs.findOpenSession(accessLogId, parentUserId)
                .map(session -> {
                    session.close(LocalDateTime.now());
                    accessLogs.save(session);
                    return true;
                })
                .orElse(false);
    }

    // --- helpers -------------------------------------------------------------

    /**
     * Classes the parent's children are actively enrolled in.
     *
     * <p>When {@code studentId} is given, it is first verified to be that parent's
     * child — otherwise a parent could name any student id and inherit their class
     * access. The source checks this in one branch and not the other.
     */
    private Set<Long> childClassIds(Long parentUserId, Long schoolId, Long studentId) {
        List<Long> studentIds = studentId != null
                ? parentStudents.findOwnedStudentId(parentUserId, studentId, schoolId)
                : parentStudents.findStudentIdsForParentUser(parentUserId, schoolId);

        if (studentIds.isEmpty()) {
            return Set.of();
        }

        return new LinkedHashSet<>(enrolments.findActiveClassIdsForStudents(studentIds));
    }

    private CameraAccessLog recordAttempt(SchoolCamera camera, Long parentUserId, Long studentId,
                                          String ipAddress, String userAgent,
                                          AccessResult result, String error, LocalDateTime at) {
        CameraAccessLog entry = new CameraAccessLog();
        entry.setCamera(camera);
        // getReferenceById rather than findById: only the foreign key is written,
        // so loading the whole row would be a wasted select per audit entry.
        entry.setParent(users.getReferenceById(parentUserId));
        if (studentId != null) {
            entry.setStudent(students.getReferenceById(studentId));
        }
        entry.setAccessStartTime(at);
        entry.setIpAddress(ipAddress == null ? "0.0.0.0" : ipAddress);
        entry.setUserAgent(userAgent);
        entry.setAccessResult(result);
        entry.setErrorMessage(error);

        // A denial is not a session: closed immediately so it never looks like an
        // abandoned open one to the sweep.
        if (result != AccessResult.SUCCESS) {
            entry.close(at);
        }

        return accessLogs.save(entry);
    }

    /**
     * The stream key from the camera's configured URL.
     *
     * <p>The source parses it out of {@code stream_url}'s last path segment. Same
     * here, falling back to the camera id when the URL has no usable path, so a
     * misconfigured camera yields a stable key rather than an empty one.
     */
    private static String streamKeyFor(SchoolCamera camera) {
        String url = camera.getStreamUrl();
        if (url != null) {
            String path = url;
            int query = path.indexOf('?');
            if (query >= 0) {
                path = path.substring(0, query);
            }
            int slash = path.lastIndexOf('/');
            if (slash >= 0 && slash < path.length() - 1) {
                return path.substring(slash + 1);
            }
        }
        return "camera-" + camera.getId();
    }

    private SchoolCamera load(Long id) {
        Long schoolId = TenantContext.requireSchoolId();
        return cameras.findByIdAndSchoolId(id, schoolId)
                .orElseThrow(() -> new ApiExceptions.ResourceNotFound(
                        "App\\Models\\SchoolCamera", id));
    }

    private static AdminCameraResponse toAdminResponse(SchoolCamera c) {
        return new AdminCameraResponse(
                c.getId(), c.getSchool().getId(),
                c.getRoom() == null ? null : c.getRoom().getId(),
                c.getRoom() == null ? null : c.getRoom().getName(),
                c.getCameraName(),
                c.getCameraType() == null ? null : c.getCameraType().getValue(),
                c.getDescription(), c.getStreamUrl(), c.getRtmpUrl(), c.getThumbnailUrl(),
                c.getStatus() == null ? null : c.getStatus().getValue(),
                c.getPrivacyLevel() == null ? null : c.getPrivacyLevel().getValue(),
                c.getInstallationDate(), c.getLocationDescription(),
                c.getLatitude(), c.getLongitude(),
                c.getCreatedAt(), c.getUpdatedAt());
    }

    /**
     * A camera as a parent sees it, with live status from the media server.
     *
     * <p>{@code is_live} was previously derived from {@code status == ACTIVE}, which
     * only says the camera is configured, not that it is publishing. Now asked of
     * the media server, cached 10s so a list of twenty cameras is not twenty HTTP
     * calls per page load.
     */
    private ParentCameraResponse toParentResponse(SchoolCamera c) {
        return new ParentCameraResponse(
                c.getId(), c.getCameraName(),
                c.getCameraType() == null ? null : c.getCameraType().getValue(),
                c.getDescription(),
                c.getRoom() == null ? null : c.getRoom().getId(),
                c.getRoom() == null ? null : c.getRoom().getName(),
                c.getThumbnailUrl(),
                c.getStatus() == null ? null : c.getStatus().getValue(),
                c.getLocationDescription(),
                c.getStatus() == CameraStatus.ACTIVE && mediaServer.isStreamLive(streamKeyFor(c)));
    }
}
