package com.schoolsaavy.assignment.service;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.fasterxml.jackson.databind.JsonNode;
import com.schoolsaavy.academics.domain.ClassRoom;
import com.schoolsaavy.academics.domain.Subject;
import com.schoolsaavy.academics.repository.AcademicYearRepository;
import com.schoolsaavy.academics.repository.ClassRoomRepository;
import com.schoolsaavy.academics.repository.SubjectRepository;
import com.schoolsaavy.assignment.domain.Assignment;
import com.schoolsaavy.assignment.domain.AssignmentStatus;
import com.schoolsaavy.assignment.domain.AssignmentSubmission;
import com.schoolsaavy.assignment.domain.AssignmentType;
import com.schoolsaavy.assignment.domain.SubmissionStatus;
import com.schoolsaavy.assignment.repository.AssignmentRepository;
import com.schoolsaavy.assignment.repository.AssignmentSubmissionRepository;
import com.schoolsaavy.common.exception.ApiExceptions;
import com.schoolsaavy.common.tenancy.TenantContext;
import com.schoolsaavy.identity.domain.School;
import com.schoolsaavy.identity.domain.Student;
import com.schoolsaavy.identity.domain.Teacher;
import com.schoolsaavy.identity.repository.SchoolRepository;
import com.schoolsaavy.identity.repository.StudentRepository;
import com.schoolsaavy.identity.repository.TeacherRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Assignments and submissions — counterpart of {@code App\Services\AssignmentService}. */
@Service
public class AssignmentService {

    private final AssignmentRepository assignmentRepository;
    private final AssignmentSubmissionRepository submissionRepository;
    private final ClassRoomRepository classRepository;
    private final SubjectRepository subjectRepository;
    private final TeacherRepository teacherRepository;
    private final StudentRepository studentRepository;
    private final SchoolRepository schoolRepository;
    private final AcademicYearRepository academicYearRepository;

    public AssignmentService(AssignmentRepository assignmentRepository,
                             AssignmentSubmissionRepository submissionRepository,
                             ClassRoomRepository classRepository,
                             SubjectRepository subjectRepository,
                             TeacherRepository teacherRepository,
                             StudentRepository studentRepository,
                             SchoolRepository schoolRepository,
                             AcademicYearRepository academicYearRepository) {
        this.assignmentRepository = assignmentRepository;
        this.submissionRepository = submissionRepository;
        this.classRepository = classRepository;
        this.subjectRepository = subjectRepository;
        this.teacherRepository = teacherRepository;
        this.studentRepository = studentRepository;
        this.schoolRepository = schoolRepository;
        this.academicYearRepository = academicYearRepository;
    }

    @JsonPropertyOrder({"id", "school_id", "class_id", "class_name", "subject_id", "subject_name",
            "teacher_id", "teacher_name", "title", "description", "instructions", "type", "status",
            "assigned_date", "due_date", "due_time", "max_marks", "attachments",
            "allow_late_submission", "grading_criteria", "is_active", "is_overdue",
            "submission_count", "graded_count", "created_at", "updated_at"})
    public record AssignmentResponse(
            @JsonProperty("id") Long id,
            @JsonProperty("school_id") Long schoolId,
            @JsonProperty("class_id") Long classId,
            @JsonProperty("class_name") String className,
            @JsonProperty("subject_id") Long subjectId,
            @JsonProperty("subject_name") String subjectName,
            @JsonProperty("teacher_id") Long teacherId,
            @JsonProperty("teacher_name") String teacherName,
            @JsonProperty("title") String title,
            @JsonProperty("description") String description,
            @JsonProperty("instructions") String instructions,
            @JsonProperty("type") String type,
            @JsonProperty("status") String status,
            @JsonProperty("assigned_date") LocalDate assignedDate,
            @JsonProperty("due_date") LocalDate dueDate,
            @JsonProperty("due_time") LocalTime dueTime,
            @JsonProperty("max_marks") int maxMarks,
            @JsonProperty("attachments") JsonNode attachments,
            @JsonProperty("allow_late_submission") boolean allowLateSubmission,
            @JsonProperty("grading_criteria") String gradingCriteria,
            @JsonProperty("is_active") boolean active,
            @JsonProperty("is_overdue") boolean overdue,
            @JsonInclude(JsonInclude.Include.NON_NULL)
            @JsonProperty("submission_count") Long submissionCount,
            @JsonInclude(JsonInclude.Include.NON_NULL)
            @JsonProperty("graded_count") Long gradedCount,
            @JsonProperty("created_at") Instant createdAt,
            @JsonProperty("updated_at") Instant updatedAt
    ) {}

    @JsonPropertyOrder({"id", "assignment_id", "student_id", "student_name", "admission_number",
            "content", "attachments", "status", "submitted_at", "marks_obtained",
            "teacher_feedback", "grading_details", "graded_at", "graded_by",
            "is_late_submission", "created_at", "updated_at"})
    public record SubmissionResponse(
            @JsonProperty("id") Long id,
            @JsonProperty("assignment_id") Long assignmentId,
            @JsonProperty("student_id") Long studentId,
            @JsonProperty("student_name") String studentName,
            @JsonProperty("admission_number") String admissionNumber,
            @JsonProperty("content") String content,
            @JsonProperty("attachments") JsonNode attachments,
            @JsonProperty("status") String status,
            @JsonProperty("submitted_at") LocalDateTime submittedAt,
            @JsonProperty("marks_obtained") BigDecimal marksObtained,
            @JsonProperty("teacher_feedback") String teacherFeedback,
            @JsonProperty("grading_details") JsonNode gradingDetails,
            @JsonProperty("graded_at") LocalDateTime gradedAt,
            @JsonProperty("graded_by") Long gradedBy,
            @JsonProperty("is_late_submission") boolean lateSubmission,
            @JsonProperty("created_at") Instant createdAt,
            @JsonProperty("updated_at") Instant updatedAt
    ) {}

    public record AssignmentInput(
            Long classId, Long subjectId, Long teacherId, String title, String description,
            String instructions, String type, String status, LocalDate assignedDate,
            LocalDate dueDate, LocalTime dueTime, Integer maxMarks, JsonNode attachments,
            Boolean allowLateSubmission, String gradingCriteria, Boolean active
    ) {}

    public record GradeInput(BigDecimal marks, String feedback, JsonNode gradingDetails) {}

    // --- reads ---------------------------------------------------------------

    @Transactional(readOnly = true)
    public Page<AssignmentResponse> list(int page, int perPage) {
        Long schoolId = TenantContext.requireSchoolId();
        return assignmentRepository
                .findBySchoolId(schoolId, PageRequest.of(page, perPage, Sort.by("dueDate").descending()))
                .map(this::toResponseWithCounts);
    }

    @Transactional(readOnly = true)
    public Page<AssignmentResponse> byClass(Long classId, int page, int perPage) {
        Long schoolId = TenantContext.requireSchoolId();
        return assignmentRepository
                .findBySchoolIdAndClassRoomId(schoolId, classId,
                        PageRequest.of(page, perPage, Sort.by("dueDate").descending()))
                .map(this::toResponseWithCounts);
    }

    @Transactional(readOnly = true)
    public Page<AssignmentResponse> byType(String type, int page, int perPage) {
        Long schoolId = TenantContext.requireSchoolId();
        return assignmentRepository
                .findBySchoolIdAndType(schoolId, AssignmentType.fromValue(type),
                        PageRequest.of(page, perPage, Sort.by("dueDate").descending()))
                .map(this::toResponseWithCounts);
    }

    @Transactional(readOnly = true)
    public AssignmentResponse get(Long id) {
        return toResponseWithCounts(load(id));
    }

    /** Upcoming work for a class over the next {@code days} days. */
    @Transactional(readOnly = true)
    public List<AssignmentResponse> upcomingForClass(Long classId, int days) {
        Long schoolId = TenantContext.requireSchoolId();
        LocalDate today = LocalDate.now();
        return assignmentRepository
                .findUpcomingForClass(schoolId, classId, today, today.plusDays(Math.max(days, 1)))
                .stream().map(this::toResponse).toList();
    }

    /** Everything visible to one student, across their active enrolments. */
    @Transactional(readOnly = true)
    public List<AssignmentResponse> forStudent(Long studentId) {
        Long schoolId = TenantContext.requireSchoolId();
        return assignmentRepository.findForStudent(schoolId, studentId)
                .stream().map(this::toResponse).toList();
    }

    @Transactional(readOnly = true)
    public Page<AssignmentResponse> forTeacher(Long teacherId, int page, int perPage) {
        Long schoolId = TenantContext.requireSchoolId();
        return assignmentRepository
                .findBySchoolIdAndTeacherId(schoolId, teacherId,
                        PageRequest.of(page, perPage, Sort.by("dueDate").descending()))
                .map(this::toResponseWithCounts);
    }

    /** Counts by status for the teacher dashboard. */
    @Transactional(readOnly = true)
    public Map<String, Object> teacherDashboard(Long userId) {
        Long schoolId = TenantContext.requireSchoolId();
        Teacher teacher = teacherRepository.findByUserId(userId)
                .orElseThrow(() -> new ApiExceptions.ResourceNotFound("Teacher profile not found"));

        Map<String, Long> byStatus = new LinkedHashMap<>();
        for (AssignmentStatus status : AssignmentStatus.values()) {
            byStatus.put(status.getValue(), 0L);
        }
        long total = 0;
        for (AssignmentRepository.StatusCount row :
                assignmentRepository.countByStatusForTeacher(schoolId, teacher.getId())) {
            byStatus.put(row.getStatus().getValue(), row.getTotal());
            total += row.getTotal();
        }

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("teacher_id", teacher.getId());
        payload.put("total_assignments", total);
        payload.put("by_status", byStatus);
        return payload;
    }

    /** Per-assignment submission breakdown. */
    @Transactional(readOnly = true)
    public Map<String, Object> submissionOverview(Long assignmentId) {
        Assignment assignment = load(assignmentId);

        Map<String, Long> byStatus = new LinkedHashMap<>();
        for (SubmissionStatus status : SubmissionStatus.values()) {
            byStatus.put(status.getValue(), 0L);
        }
        long total = 0;
        for (AssignmentSubmissionRepository.StatusCount row :
                submissionRepository.countByStatusForAssignment(assignmentId)) {
            byStatus.put(row.getStatus().getValue(), row.getTotal());
            total += row.getTotal();
        }

        long enrolled = classRepository.countActiveStudents(assignment.getClassRoom().getId());

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("assignment_id", assignmentId);
        payload.put("enrolled_students", enrolled);
        payload.put("total_submissions", total);
        // Students with no submission row at all — the register shows "pending"
        // only once a row exists, so this is the real not-started count.
        payload.put("not_submitted", Math.max(enrolled - total, 0));
        payload.put("by_status", byStatus);
        payload.put("average_marks", submissionRepository.averageMarks(assignmentId));
        payload.put("submissions", submissionRepository
                .findByAssignmentIdOrderByStudentIdAsc(assignmentId)
                .stream().map(AssignmentService::toResponse).toList());
        return payload;
    }

    @Transactional(readOnly = true)
    public SubmissionResponse studentSubmission(Long assignmentId, Long studentId) {
        load(assignmentId);   // tenant guard
        return submissionRepository.findByAssignmentIdAndStudentId(assignmentId, studentId)
                .map(AssignmentService::toResponse)
                .orElseThrow(() -> new ApiExceptions.ResourceNotFound("Submission not found"));
    }

    @Transactional(readOnly = true)
    public Map<String, Object> statistics() {
        Long schoolId = TenantContext.requireSchoolId();
        Page<Assignment> all = assignmentRepository.findBySchoolId(schoolId, PageRequest.of(0, 1));

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("total_assignments", all.getTotalElements());
        return payload;
    }

    // --- writes --------------------------------------------------------------

    @Transactional
    public AssignmentResponse create(AssignmentInput input) {
        Long schoolId = TenantContext.requireSchoolId();
        School school = schoolRepository.findById(schoolId)
                .orElseThrow(() -> new ApiExceptions.ResourceNotFound("School not found"));

        Assignment a = new Assignment();
        a.setSchool(school);
        a.setAcademicYear(academicYearRepository.findCurrentActiveForSchool(schoolId).orElse(null));
        a.setClassRoom(requireClass(input.classId(), schoolId));
        a.setSubject(requireSubject(input.subjectId(), schoolId));
        a.setTeacher(requireTeacher(input.teacherId(), schoolId));
        a.setTitle(input.title());
        a.setDescription(input.description());
        a.setInstructions(input.instructions());
        a.setType(input.type() != null ? AssignmentType.fromValue(input.type()) : AssignmentType.HOMEWORK);
        a.setStatus(input.status() != null ? AssignmentStatus.fromValue(input.status()) : AssignmentStatus.DRAFT);
        a.setAssignedDate(input.assignedDate() != null ? input.assignedDate() : LocalDate.now());
        a.setDueDate(input.dueDate());
        a.setDueTime(input.dueTime());
        a.setMaxMarks(input.maxMarks() != null ? input.maxMarks() : 100);
        a.setAttachments(input.attachments());
        a.setAllowLateSubmission(Boolean.TRUE.equals(input.allowLateSubmission()));
        a.setGradingCriteria(input.gradingCriteria());
        a.setActive(input.active() == null || input.active());

        requireDueAfterAssigned(a);
        return toResponseWithCounts(assignmentRepository.save(a));
    }

    @Transactional
    public AssignmentResponse update(Long id, AssignmentInput input) {
        Assignment a = load(id);
        Long schoolId = a.getSchool().getId();

        if (input.classId() != null) {
            a.setClassRoom(requireClass(input.classId(), schoolId));
        }
        if (input.subjectId() != null) {
            a.setSubject(requireSubject(input.subjectId(), schoolId));
        }
        if (input.teacherId() != null) {
            a.setTeacher(requireTeacher(input.teacherId(), schoolId));
        }
        if (input.title() != null) {
            a.setTitle(input.title());
        }
        if (input.description() != null) {
            a.setDescription(input.description());
        }
        if (input.instructions() != null) {
            a.setInstructions(input.instructions());
        }
        if (input.type() != null) {
            a.setType(AssignmentType.fromValue(input.type()));
        }
        if (input.status() != null) {
            a.setStatus(AssignmentStatus.fromValue(input.status()));
        }
        if (input.assignedDate() != null) {
            a.setAssignedDate(input.assignedDate());
        }
        if (input.dueDate() != null) {
            a.setDueDate(input.dueDate());
        }
        if (input.dueTime() != null) {
            a.setDueTime(input.dueTime());
        }
        if (input.maxMarks() != null) {
            a.setMaxMarks(input.maxMarks());
        }
        if (input.attachments() != null) {
            a.setAttachments(input.attachments());
        }
        if (input.allowLateSubmission() != null) {
            a.setAllowLateSubmission(input.allowLateSubmission());
        }
        if (input.gradingCriteria() != null) {
            a.setGradingCriteria(input.gradingCriteria());
        }
        if (input.active() != null) {
            a.setActive(input.active());
        }

        requireDueAfterAssigned(a);
        return toResponseWithCounts(assignmentRepository.save(a));
    }

    /** Hard delete — no soft deletes on this table; submissions cascade. */
    @Transactional
    public void delete(Long id) {
        assignmentRepository.delete(load(id));
    }

    /**
     * Records a student's submission.
     *
     * <p>Upserts on {@code (assignment_id, student_id)}: resubmitting overwrites the
     * previous attempt rather than versioning it.
     */
    @Transactional
    public SubmissionResponse submit(Long assignmentId, Long studentId,
                                     String content, JsonNode attachments) {
        Assignment assignment = load(assignmentId);
        LocalDateTime now = LocalDateTime.now();

        if (!assignment.acceptsSubmissionAt(now)) {
            throw new ApiExceptions.BusinessRule(
                    assignment.isOverdue(now)
                            ? "This assignment is past its due date and does not accept late submissions."
                            : "This assignment is not open for submissions.");
        }

        Student student = requireStudent(studentId, assignment.getSchool().getId());

        AssignmentSubmission submission = submissionRepository
                .findByAssignmentIdAndStudentId(assignmentId, studentId)
                .orElseGet(() -> {
                    AssignmentSubmission s = new AssignmentSubmission();
                    s.setAssignment(assignment);
                    s.setStudent(student);
                    return s;
                });

        submission.submit(content, attachments, now);
        return toResponse(submissionRepository.save(submission));
    }

    /** Grades a submission, applying {@link GradingRules}. */
    @Transactional
    public SubmissionResponse grade(Long submissionId, Long graderUserId, GradeInput input) {
        Long schoolId = TenantContext.requireSchoolId();

        AssignmentSubmission submission = submissionRepository
                .findByIdForSchool(submissionId, schoolId)
                .orElseThrow(() -> new ApiExceptions.ResourceNotFound(
                        "App\\Models\\AssignmentSubmission", submissionId));

        if (!submission.canBeGraded()) {
            throw new ApiExceptions.BusinessRule("Submission cannot be graded.");
        }

        GradingRules.validate(submission.getAssignment(), input.marks(), input.feedback());

        Teacher grader = teacherRepository.findByUserId(graderUserId).orElse(null);
        submission.applyGrade(input.marks(), input.feedback(), input.gradingDetails(),
                grader, LocalDateTime.now());

        return toResponse(submissionRepository.save(submission));
    }

    /** Sends work back for revision — clears the mark, keeps the feedback. */
    @Transactional
    public SubmissionResponse returnForRevision(Long submissionId, String feedback) {
        Long schoolId = TenantContext.requireSchoolId();

        AssignmentSubmission submission = submissionRepository
                .findByIdForSchool(submissionId, schoolId)
                .orElseThrow(() -> new ApiExceptions.ResourceNotFound(
                        "App\\Models\\AssignmentSubmission", submissionId));

        if (feedback == null || feedback.isBlank()) {
            throw ApiExceptions.Validation.of("feedback",
                    "Feedback is required when returning a submission for revision.");
        }

        submission.returnForRevision(feedback, LocalDateTime.now());
        return toResponse(submissionRepository.save(submission));
    }

    // --- helpers -------------------------------------------------------------

    private Assignment load(Long id) {
        Long schoolId = TenantContext.requireSchoolId();
        return assignmentRepository.findByIdAndSchoolId(id, schoolId)
                .orElseThrow(() -> new ApiExceptions.ResourceNotFound("App\\Models\\Assignment", id));
    }

    /** Not enforced by the source, but a due date before the assigned date is nonsense. */
    private static void requireDueAfterAssigned(Assignment a) {
        if (a.getAssignedDate() != null && a.getDueDate() != null
                && a.getDueDate().isBefore(a.getAssignedDate())) {
            throw ApiExceptions.Validation.of("due_date",
                    "The due date field must be after or equal to the assigned date.");
        }
    }

    private ClassRoom requireClass(Long id, Long schoolId) {
        return classRepository.findByIdAndSchoolId(id, schoolId)
                .orElseThrow(() -> ApiExceptions.Validation.of("class_id", "The selected class id is invalid."));
    }

    private Subject requireSubject(Long id, Long schoolId) {
        return subjectRepository.findByIdAndSchoolId(id, schoolId)
                .orElseThrow(() -> ApiExceptions.Validation.of("subject_id", "The selected subject id is invalid."));
    }

    private Teacher requireTeacher(Long id, Long schoolId) {
        Teacher t = teacherRepository.findById(id)
                .orElseThrow(() -> ApiExceptions.Validation.of("teacher_id", "The selected teacher id is invalid."));
        if (!t.getSchool().getId().equals(schoolId)) {
            throw ApiExceptions.Validation.of("teacher_id", "The selected teacher id is invalid.");
        }
        return t;
    }

    private Student requireStudent(Long id, Long schoolId) {
        Student s = studentRepository.findById(id)
                .orElseThrow(() -> ApiExceptions.Validation.of("student_id", "The selected student id is invalid."));
        if (!s.getSchool().getId().equals(schoolId)) {
            throw ApiExceptions.Validation.of("student_id", "The selected student id is invalid.");
        }
        return s;
    }

    private AssignmentResponse toResponseWithCounts(Assignment a) {
        long submitted = submissionRepository.countByAssignmentIdAndStatus(a.getId(), SubmissionStatus.SUBMITTED);
        long graded = submissionRepository.countByAssignmentIdAndStatus(a.getId(), SubmissionStatus.GRADED);
        return build(a, submitted + graded, graded);
    }

    private AssignmentResponse toResponse(Assignment a) {
        return build(a, null, null);
    }

    private static AssignmentResponse build(Assignment a, Long submissionCount, Long gradedCount) {
        Teacher t = a.getTeacher();
        return new AssignmentResponse(
                a.getId(), a.getSchool().getId(),
                a.getClassRoom().getId(), a.getClassRoom().getDisplayName(),
                a.getSubject().getId(), a.getSubject().getName(),
                t.getId(), t.getUser() == null ? null : t.getUser().getName(),
                a.getTitle(), a.getDescription(), a.getInstructions(),
                a.getType() == null ? null : a.getType().getValue(),
                a.getStatus() == null ? null : a.getStatus().getValue(),
                a.getAssignedDate(), a.getDueDate(), a.getDueTime(), a.getMaxMarks(),
                a.getAttachments(), a.isAllowLateSubmission(), a.getGradingCriteria(),
                a.isActive(), a.isOverdue(LocalDateTime.now()),
                submissionCount, gradedCount,
                a.getCreatedAt(), a.getUpdatedAt());
    }

    private static SubmissionResponse toResponse(AssignmentSubmission s) {
        Student st = s.getStudent();
        return new SubmissionResponse(
                s.getId(), s.getAssignment().getId(),
                st.getId(), st.getFullName(), st.getAdmissionNumber(),
                s.getContent(), s.getAttachments(),
                s.getStatus() == null ? null : s.getStatus().getValue(),
                s.getSubmittedAt(), s.getMarksObtained(), s.getTeacherFeedback(),
                s.getGradingDetails(), s.getGradedAt(),
                s.getGradedBy() == null ? null : s.getGradedBy().getId(),
                s.isLateSubmission(), s.getCreatedAt(), s.getUpdatedAt());
    }
}
