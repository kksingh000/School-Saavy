package com.schoolsaavy.monitoring.service;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.schoolsaavy.common.exception.ApiExceptions;
import com.schoolsaavy.common.tenancy.TenantContext;
import com.schoolsaavy.identity.domain.School;
import com.schoolsaavy.identity.domain.Student;
import com.schoolsaavy.identity.domain.User;
import com.schoolsaavy.identity.repository.SchoolRepository;
import com.schoolsaavy.identity.repository.StudentRepository;
import com.schoolsaavy.identity.repository.UserRepository;
import com.schoolsaavy.monitoring.domain.CameraPermission;
import com.schoolsaavy.monitoring.domain.PermissionType;
import com.schoolsaavy.monitoring.domain.RequestStatus;
import com.schoolsaavy.monitoring.domain.SchoolCamera;
import com.schoolsaavy.monitoring.repository.CameraPermissionRepository;
import com.schoolsaavy.monitoring.repository.SchoolCameraRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDateTime;

/**
 * The camera permission request and approval workflow.
 *
 * <p><b>Read {@link CameraAccessRules} before relying on this.</b> In the source
 * these rows do not gate access at all (A39) — a parent with a child in the
 * camera's class can watch whether or not a permission exists. This service
 * manages the workflow faithfully; whether the workflow is <em>enforced</em> is
 * governed by {@link CameraAccessProperties}.
 */
@Service
public class CameraPermissionService {

    private final CameraPermissionRepository permissions;
    private final SchoolCameraRepository cameras;
    private final SchoolRepository schools;
    private final UserRepository users;
    private final StudentRepository students;

    public CameraPermissionService(CameraPermissionRepository permissions,
                                   SchoolCameraRepository cameras,
                                   SchoolRepository schools,
                                   UserRepository users,
                                   StudentRepository students) {
        this.permissions = permissions;
        this.cameras = cameras;
        this.schools = schools;
        this.users = users;
        this.students = students;
    }

    @JsonPropertyOrder({"id", "school_id", "camera_id", "camera_name", "parent_id", "parent_name",
            "student_id", "student_name", "access_granted", "access_start_time",
            "access_end_time", "permission_type", "justification", "request_status",
            "approved_by", "approved_by_name", "approved_at", "rejection_reason",
            "is_currently_active", "created_at", "updated_at"})
    public record PermissionResponse(
            @JsonProperty("id") Long id,
            @JsonProperty("school_id") Long schoolId,
            @JsonProperty("camera_id") Long cameraId,
            @JsonProperty("camera_name") String cameraName,
            @JsonProperty("parent_id") Long parentId,
            @JsonProperty("parent_name") String parentName,
            @JsonProperty("student_id") Long studentId,
            @JsonProperty("student_name") String studentName,
            @JsonProperty("access_granted") boolean accessGranted,
            @JsonProperty("access_start_time") LocalDateTime accessStartTime,
            @JsonProperty("access_end_time") LocalDateTime accessEndTime,
            @JsonProperty("permission_type") String permissionType,
            @JsonProperty("justification") String justification,
            @JsonProperty("request_status") String requestStatus,
            @JsonProperty("approved_by") Long approvedBy,
            @JsonProperty("approved_by_name") String approvedByName,
            @JsonProperty("approved_at") LocalDateTime approvedAt,
            @JsonProperty("rejection_reason") String rejectionReason,
            @JsonProperty("is_currently_active") boolean currentlyActive,
            @JsonProperty("created_at") Instant createdAt,
            @JsonProperty("updated_at") Instant updatedAt
    ) {}

    public record CreateInput(
            Long cameraId, Long parentId, Long studentId,
            String permissionType, LocalDateTime accessStartTime, LocalDateTime accessEndTime,
            String justification
    ) {}

    @Transactional(readOnly = true)
    public Page<PermissionResponse> list(String status, Long cameraId, Long parentId,
                                         int page, int perPage) {
        Long schoolId = TenantContext.requireSchoolId();

        return permissions.search(
                        schoolId,
                        status == null ? null : RequestStatus.fromValue(status),
                        cameraId, parentId,
                        PageRequest.of(page, perPage))
                .map(CameraPermissionService::toResponse);
    }

    /**
     * Creates or replaces a permission request.
     *
     * <p>An upsert on {@code (camera_id, parent_id, student_id)}, which is unique —
     * a plain insert would fail on a second request for the same trio. Re-requesting
     * resets an earlier rejection to {@code pending} rather than leaving the parent
     * stuck with it.
     */
    @Transactional
    public PermissionResponse request(CreateInput input) {
        Long schoolId = TenantContext.requireSchoolId();

        School school = schools.findById(schoolId)
                .orElseThrow(() -> new ApiExceptions.ResourceNotFound("School not found"));
        SchoolCamera camera = cameras.findByIdAndSchoolId(input.cameraId(), schoolId)
                .orElseThrow(() -> ApiExceptions.Validation.of(
                        "camera_id", "The selected camera id is invalid."));
        User parent = users.findById(input.parentId())
                .orElseThrow(() -> ApiExceptions.Validation.of(
                        "parent_id", "The selected parent id is invalid."));
        Student student = requireStudent(input.studentId(), schoolId);

        CameraPermission permission = permissions
                .findGrant(camera.getId(), parent.getId(), student.getId())
                .orElseGet(CameraPermission::new);

        permission.setSchool(school);
        permission.setCamera(camera);
        permission.setParent(parent);
        permission.setStudent(student);
        permission.setPermissionType(PermissionType.fromValue(input.permissionType()));
        permission.setAccessStartTime(input.accessStartTime());
        permission.setAccessEndTime(input.accessEndTime());
        permission.setJustification(input.justification());

        // A fresh request starts unapproved and switched off, whatever it was
        // before — the column defaults, restated because this path also reuses
        // an existing row.
        permission.setRequestStatus(RequestStatus.PENDING);
        permission.setAccessGranted(false);
        permission.setApprovedBy(null);
        permission.setApprovedAt(null);
        permission.setRejectionReason(null);

        if (input.accessEndTime() != null && input.accessStartTime() != null
                && !input.accessEndTime().isAfter(input.accessStartTime())) {
            throw ApiExceptions.Validation.of("access_end_time",
                    "The access end time must be a date after access start time.");
        }

        return toResponse(permissions.save(permission));
    }

    @Transactional
    public PermissionResponse approve(Long permissionId, Long approverUserId,
                                      LocalDateTime start, LocalDateTime end) {
        CameraPermission permission = load(permissionId);
        User approver = users.findById(approverUserId)
                .orElseThrow(() -> new ApiExceptions.ResourceNotFound(
                        "App\\Models\\User", approverUserId));

        if (start != null) {
            permission.setAccessStartTime(start);
        }
        if (end != null) {
            permission.setAccessEndTime(end);
        }
        permission.approve(approver);

        return toResponse(permissions.save(permission));
    }

    @Transactional
    public PermissionResponse reject(Long permissionId, Long approverUserId, String reason) {
        CameraPermission permission = load(permissionId);
        User approver = users.findById(approverUserId)
                .orElseThrow(() -> new ApiExceptions.ResourceNotFound(
                        "App\\Models\\User", approverUserId));

        permission.reject(approver, reason);
        return toResponse(permissions.save(permission));
    }

    /**
     * Switches access off without rejecting the request.
     *
     * <p>Distinct from {@link #reject}: the approval stands, so it can be switched
     * back on without the parent re-requesting.
     */
    @Transactional
    public PermissionResponse revoke(Long permissionId) {
        CameraPermission permission = load(permissionId);
        permission.revoke();
        return toResponse(permissions.save(permission));
    }

    private CameraPermission load(Long id) {
        Long schoolId = TenantContext.requireSchoolId();
        return permissions.findByIdAndSchoolId(id, schoolId)
                .orElseThrow(() -> new ApiExceptions.ResourceNotFound(
                        "App\\Models\\CameraPermission", id));
    }

    private Student requireStudent(Long id, Long schoolId) {
        Student student = students.findById(id)
                .orElseThrow(() -> ApiExceptions.Validation.of(
                        "student_id", "The selected student id is invalid."));
        if (!student.getSchool().getId().equals(schoolId)) {
            throw ApiExceptions.Validation.of("student_id", "The selected student id is invalid.");
        }
        return student;
    }

    private static PermissionResponse toResponse(CameraPermission p) {
        User approver = p.getApprovedBy();
        return new PermissionResponse(
                p.getId(), p.getSchool().getId(),
                p.getCamera().getId(), p.getCamera().getCameraName(),
                p.getParent().getId(), p.getParent().getName(),
                p.getStudent().getId(), p.getStudent().getFullName(),
                p.isAccessGranted(), p.getAccessStartTime(), p.getAccessEndTime(),
                p.getPermissionType() == null ? null : p.getPermissionType().getValue(),
                p.getJustification(),
                p.getRequestStatus() == null ? null : p.getRequestStatus().getValue(),
                approver == null ? null : approver.getId(),
                approver == null ? null : approver.getName(),
                p.getApprovedAt(), p.getRejectionReason(),
                // Computed rather than read off request_status, which goes stale —
                // nothing in the source ever writes 'expired' (A42).
                p.isActiveAt(LocalDateTime.now()),
                p.getCreatedAt(), p.getUpdatedAt());
    }
}
