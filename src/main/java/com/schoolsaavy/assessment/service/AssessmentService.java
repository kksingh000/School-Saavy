package com.schoolsaavy.assessment.service;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.fasterxml.jackson.databind.JsonNode;
import com.schoolsaavy.academics.domain.ClassRoom;
import com.schoolsaavy.academics.domain.Subject;
import com.schoolsaavy.academics.repository.AcademicYearRepository;
import com.schoolsaavy.academics.repository.ClassRoomRepository;
import com.schoolsaavy.academics.repository.SubjectRepository;
import com.schoolsaavy.assessment.domain.Assessment;
import com.schoolsaavy.assessment.domain.AssessmentStatus;
import com.schoolsaavy.assessment.domain.AssessmentType;
import com.schoolsaavy.assessment.repository.AssessmentRepository;
import com.schoolsaavy.assessment.repository.AssessmentResultRepository;
import com.schoolsaavy.assessment.repository.AssessmentTypeRepository;
import com.schoolsaavy.common.exception.ApiExceptions;
import com.schoolsaavy.common.tenancy.TenantContext;
import com.schoolsaavy.identity.domain.School;
import com.schoolsaavy.identity.domain.Teacher;
import com.schoolsaavy.identity.repository.SchoolRepository;
import com.schoolsaavy.identity.repository.TeacherRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.LinkedHashMap;
import java.util.Map;

/** Assessments — counterpart of {@code App\Services} logic behind `AssessmentController`. */
@Service
public class AssessmentService {

    private final AssessmentRepository assessmentRepository;
    private final AssessmentTypeRepository typeRepository;
    private final AssessmentResultRepository resultRepository;
    private final ClassRoomRepository classRepository;
    private final SubjectRepository subjectRepository;
    private final TeacherRepository teacherRepository;
    private final SchoolRepository schoolRepository;
    private final AcademicYearRepository academicYearRepository;

    public AssessmentService(AssessmentRepository assessmentRepository,
                             AssessmentTypeRepository typeRepository,
                             AssessmentResultRepository resultRepository,
                             ClassRoomRepository classRepository,
                             SubjectRepository subjectRepository,
                             TeacherRepository teacherRepository,
                             SchoolRepository schoolRepository,
                             AcademicYearRepository academicYearRepository) {
        this.assessmentRepository = assessmentRepository;
        this.typeRepository = typeRepository;
        this.resultRepository = resultRepository;
        this.classRepository = classRepository;
        this.subjectRepository = subjectRepository;
        this.teacherRepository = teacherRepository;
        this.schoolRepository = schoolRepository;
        this.academicYearRepository = academicYearRepository;
    }

    @JsonPropertyOrder({"id", "school_id", "assessment_type_id", "assessment_type_name",
            "class_id", "class_name", "subject_id", "subject_name", "teacher_id", "teacher_name",
            "title", "code", "description", "assessment_date", "start_time", "end_time",
            "duration_minutes", "total_marks", "passing_marks", "marking_scheme",
            "syllabus_covered", "topics", "instructions", "status", "academic_year", "term",
            "is_active", "custom_fields", "created_at", "updated_at"})
    public record AssessmentResponse(
            @JsonProperty("id") Long id,
            @JsonProperty("school_id") Long schoolId,
            @JsonProperty("assessment_type_id") Long assessmentTypeId,
            @JsonProperty("assessment_type_name") String assessmentTypeName,
            @JsonProperty("class_id") Long classId,
            @JsonProperty("class_name") String className,
            @JsonProperty("subject_id") Long subjectId,
            @JsonProperty("subject_name") String subjectName,
            @JsonProperty("teacher_id") Long teacherId,
            @JsonProperty("teacher_name") String teacherName,
            @JsonProperty("title") String title,
            @JsonProperty("code") String code,
            @JsonProperty("description") String description,
            @JsonProperty("assessment_date") LocalDate assessmentDate,
            @JsonProperty("start_time") LocalTime startTime,
            @JsonProperty("end_time") LocalTime endTime,
            @JsonProperty("duration_minutes") int durationMinutes,
            @JsonProperty("total_marks") int totalMarks,
            @JsonProperty("passing_marks") int passingMarks,
            @JsonProperty("marking_scheme") JsonNode markingScheme,
            @JsonProperty("syllabus_covered") String syllabusCovered,
            @JsonProperty("topics") JsonNode topics,
            @JsonProperty("instructions") JsonNode instructions,
            @JsonProperty("status") String status,
            @JsonProperty("academic_year") String academicYear,
            @JsonProperty("term") String term,
            @JsonProperty("is_active") boolean active,
            @JsonProperty("custom_fields") JsonNode customFields,
            @JsonProperty("created_at") Instant createdAt,
            @JsonProperty("updated_at") Instant updatedAt
    ) {}

    public record AssessmentInput(
            Long assessmentTypeId, Long classId, Long subjectId, Long teacherId,
            String title, String code, String description, LocalDate assessmentDate,
            LocalTime startTime, LocalTime endTime, Integer durationMinutes,
            Integer totalMarks, Integer passingMarks, JsonNode markingScheme,
            String syllabusCovered, JsonNode topics, JsonNode instructions,
            String status, String academicYear, String term, Boolean active, JsonNode customFields
    ) {}

    // --- reads ---------------------------------------------------------------

    @Transactional(readOnly = true)
    public Page<AssessmentResponse> list(int page, int perPage) {
        Long schoolId = TenantContext.requireSchoolId();
        return assessmentRepository.findBySchoolId(schoolId,
                        PageRequest.of(page, perPage, Sort.by("assessmentDate").descending()))
                .map(AssessmentService::toResponse);
    }

    @Transactional(readOnly = true)
    public Page<AssessmentResponse> upcoming(int page, int perPage) {
        Long schoolId = TenantContext.requireSchoolId();
        return assessmentRepository.findUpcoming(schoolId, LocalDate.now(), PageRequest.of(page, perPage))
                .map(AssessmentService::toResponse);
    }

    @Transactional(readOnly = true)
    public Page<AssessmentResponse> completed(int page, int perPage) {
        Long schoolId = TenantContext.requireSchoolId();
        return assessmentRepository.findCompleted(schoolId, PageRequest.of(page, perPage))
                .map(AssessmentService::toResponse);
    }

    @Transactional(readOnly = true)
    public Page<AssessmentResponse> byClass(Long classId, int page, int perPage) {
        Long schoolId = TenantContext.requireSchoolId();
        return assessmentRepository.findBySchoolIdAndClassRoomId(schoolId, classId,
                        PageRequest.of(page, perPage, Sort.by("assessmentDate").descending()))
                .map(AssessmentService::toResponse);
    }

    @Transactional(readOnly = true)
    public Page<AssessmentResponse> bySubject(Long subjectId, int page, int perPage) {
        Long schoolId = TenantContext.requireSchoolId();
        return assessmentRepository.findBySchoolIdAndSubjectId(schoolId, subjectId,
                        PageRequest.of(page, perPage, Sort.by("assessmentDate").descending()))
                .map(AssessmentService::toResponse);
    }

    @Transactional(readOnly = true)
    public Page<AssessmentResponse> byType(Long typeId, int page, int perPage) {
        Long schoolId = TenantContext.requireSchoolId();
        return assessmentRepository.findBySchoolIdAndAssessmentTypeId(schoolId, typeId,
                        PageRequest.of(page, perPage, Sort.by("assessmentDate").descending()))
                .map(AssessmentService::toResponse);
    }

    @Transactional(readOnly = true)
    public AssessmentResponse get(Long id) {
        return toResponse(load(id));
    }

    @Transactional(readOnly = true)
    public Map<String, Object> statistics() {
        Long schoolId = TenantContext.requireSchoolId();

        Map<String, Long> byStatus = new LinkedHashMap<>();
        for (AssessmentStatus status : AssessmentStatus.values()) {
            byStatus.put(status.getValue(), 0L);
        }
        long total = 0;
        for (AssessmentRepository.StatusCount row : assessmentRepository.countByStatus(schoolId)) {
            byStatus.put(row.getStatus().getValue(), row.getTotal());
            total += row.getTotal();
        }

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("total_assessments", total);
        payload.put("by_status", byStatus);
        return payload;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> teacherDashboard(Long userId, int page, int perPage) {
        Long schoolId = TenantContext.requireSchoolId();
        Teacher teacher = teacherRepository.findByUserId(userId)
                .orElseThrow(() -> new ApiExceptions.ResourceNotFound("Teacher profile not found"));

        var assessments = assessmentRepository.findBySchoolIdAndTeacherId(schoolId, teacher.getId(),
                PageRequest.of(page, perPage, Sort.by("assessmentDate").descending()));

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("teacher_id", teacher.getId());
        payload.put("total_assessments", assessments.getTotalElements());
        payload.put("assessments", assessments.map(AssessmentService::toResponse).getContent());
        return payload;
    }

    /** Marks distribution for one assessment. */
    @Transactional(readOnly = true)
    public Map<String, Object> assessmentStatistics(Long assessmentId) {
        Assessment assessment = load(assessmentId);

        var stats = resultRepository.statisticsFor(assessmentId);
        long entered = resultRepository.countByAssessmentId(assessmentId);
        long passed = resultRepository.countPassed(assessmentId);
        long enrolled = classRepository.countActiveStudents(assessment.getClassRoom().getId());

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("assessment_id", assessmentId);
        payload.put("total_marks", assessment.getTotalMarks());
        payload.put("passing_marks", assessment.getPassingMarks());
        payload.put("enrolled_students", enrolled);
        payload.put("results_entered", entered);
        payload.put("results_pending", Math.max(enrolled - entered, 0));
        payload.put("passed", passed);
        payload.put("failed", Math.max(stats.getTotalCounted() - passed, 0));
        payload.put("average_marks", stats.getAverageMarks());
        payload.put("highest_marks", stats.getHighestMarks());
        payload.put("lowest_marks", stats.getLowestMarks());
        // Pass rate excludes absent and exempted, matching the average.
        payload.put("pass_percentage", stats.getTotalCounted() == 0
                ? null
                : Math.round((passed * 10000.0) / stats.getTotalCounted()) / 100.0);
        return payload;
    }

    // --- writes --------------------------------------------------------------

    @Transactional
    public AssessmentResponse create(AssessmentInput input) {
        Long schoolId = TenantContext.requireSchoolId();
        School school = schoolRepository.findById(schoolId)
                .orElseThrow(() -> new ApiExceptions.ResourceNotFound("School not found"));

        Assessment a = new Assessment();
        a.setSchool(school);
        a.setAcademicYearRef(academicYearRepository.findCurrentActiveForSchool(schoolId).orElse(null));
        apply(a, input, schoolId, true);
        validate(a);

        return toResponse(assessmentRepository.save(a));
    }

    @Transactional
    public AssessmentResponse update(Long id, AssessmentInput input) {
        Assessment a = load(id);
        apply(a, input, a.getSchool().getId(), false);
        validate(a);
        return toResponse(assessmentRepository.save(a));
    }

    /**
     * Sets the status explicitly.
     *
     * <p>Unlike the scheduler, this accepts any target — an admin may cancel an
     * assessment mid-window, or reopen one the clock has already completed.
     */
    @Transactional
    public AssessmentResponse updateStatus(Long id, String status) {
        Assessment a = load(id);
        a.setStatus(AssessmentStatus.fromValue(status));
        return toResponse(assessmentRepository.save(a));
    }

    /**
     * Publishes every result for an assessment and moves it to
     * {@code results_published}.
     *
     * <p>Already-published results keep their original timestamp, so republishing
     * after a late entry does not rewrite when the rest became visible.
     */
    @Transactional
    public Map<String, Object> publishResults(Long id, Long userId) {
        Assessment a = load(id);

        if (!a.getStatus().acceptsResults()) {
            throw new ApiExceptions.BusinessRule(
                    "Results can only be published for a completed assessment.");
        }

        int published = resultRepository.publishAllForAssessment(id, userId, Instant.now());
        a.setStatus(AssessmentStatus.RESULTS_PUBLISHED);
        assessmentRepository.save(a);

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("assessment_id", id);
        payload.put("newly_published", published);
        payload.put("status", a.getStatus().getValue());
        return payload;
    }

    @Transactional
    public void delete(Long id) {
        assessmentRepository.delete(load(id));
    }

    // --- helpers -------------------------------------------------------------

    Assessment load(Long id) {
        Long schoolId = TenantContext.requireSchoolId();
        return assessmentRepository.findByIdAndSchoolId(id, schoolId)
                .orElseThrow(() -> new ApiExceptions.ResourceNotFound("App\\Models\\Assessment", id));
    }

    private void apply(Assessment a, AssessmentInput in, Long schoolId, boolean creating) {
        if (in.assessmentTypeId() != null || creating) {
            a.setAssessmentType(requireType(in.assessmentTypeId(), schoolId));
        }
        if (in.classId() != null || creating) {
            a.setClassRoom(requireClass(in.classId(), schoolId));
        }
        if (in.subjectId() != null || creating) {
            a.setSubject(requireSubject(in.subjectId(), schoolId));
        }
        if (in.teacherId() != null || creating) {
            a.setTeacher(requireTeacher(in.teacherId(), schoolId));
        }
        if (in.title() != null) {
            a.setTitle(in.title());
        }
        if (in.code() != null) {
            a.setCode(in.code());
        }
        if (in.description() != null) {
            a.setDescription(in.description());
        }
        if (in.assessmentDate() != null) {
            a.setAssessmentDate(in.assessmentDate());
        }
        if (in.startTime() != null) {
            a.setStartTime(in.startTime());
        }
        if (in.endTime() != null) {
            a.setEndTime(in.endTime());
        }
        if (in.totalMarks() != null) {
            a.setTotalMarks(in.totalMarks());
        }
        if (in.passingMarks() != null) {
            a.setPassingMarks(in.passingMarks());
        }
        if (in.markingScheme() != null) {
            a.setMarkingScheme(in.markingScheme());
        }
        if (in.syllabusCovered() != null) {
            a.setSyllabusCovered(in.syllabusCovered());
        }
        if (in.topics() != null) {
            a.setTopics(in.topics());
        }
        if (in.instructions() != null) {
            a.setInstructions(in.instructions());
        }
        if (in.status() != null) {
            a.setStatus(AssessmentStatus.fromValue(in.status()));
        }
        if (in.term() != null) {
            a.setTerm(in.term());
        }
        if (in.active() != null) {
            a.setActive(in.active());
        }
        if (in.customFields() != null) {
            a.setCustomFields(in.customFields());
        }

        // The free-text year label defaults to the school's current year, keeping
        // it consistent with the FK rather than leaving it blank.
        if (in.academicYear() != null) {
            a.setAcademicYearLabel(in.academicYear());
        } else if (a.getAcademicYearLabel() == null) {
            a.setAcademicYearLabel(a.getAcademicYearRef() != null
                    ? a.getAcademicYearRef().getYearLabel()
                    : String.valueOf(LocalDate.now().getYear()));
        }

        // Duration is derived when not supplied, so it cannot contradict the window.
        if (in.durationMinutes() != null) {
            a.setDurationMinutes(in.durationMinutes());
        } else if (a.getStartTime() != null && a.getEndTime() != null) {
            a.setDurationMinutes((int) java.time.Duration
                    .between(a.getStartTime(), a.getEndTime()).toMinutes());
        }
    }

    private static void validate(Assessment a) {
        if (a.getStartTime() != null && a.getEndTime() != null
                && !a.getStartTime().isBefore(a.getEndTime())) {
            throw ApiExceptions.Validation.of("end_time",
                    "The end time field must be after the start time.");
        }
        if (a.getPassingMarks() > a.getTotalMarks()) {
            // Not checked by the source; a pass mark above the total makes the
            // assessment unpassable by construction.
            throw ApiExceptions.Validation.of("passing_marks",
                    "The passing marks field must not be greater than the total marks.");
        }
    }

    private AssessmentType requireType(Long id, Long schoolId) {
        return typeRepository.findByIdAndSchoolId(id, schoolId)
                .orElseThrow(() -> ApiExceptions.Validation.of(
                        "assessment_type_id", "The selected assessment type id is invalid."));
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

    static AssessmentResponse toResponse(Assessment a) {
        Teacher t = a.getTeacher();
        return new AssessmentResponse(
                a.getId(), a.getSchool().getId(),
                a.getAssessmentType().getId(), a.getAssessmentType().getDisplayName(),
                a.getClassRoom().getId(), a.getClassRoom().getDisplayName(),
                a.getSubject().getId(), a.getSubject().getName(),
                t.getId(), t.getUser() == null ? null : t.getUser().getName(),
                a.getTitle(), a.getCode(), a.getDescription(),
                a.getAssessmentDate(), a.getStartTime(), a.getEndTime(),
                a.getDurationMinutes(), a.getTotalMarks(), a.getPassingMarks(),
                a.getMarkingScheme(), a.getSyllabusCovered(), a.getTopics(), a.getInstructions(),
                a.getStatus() == null ? null : a.getStatus().getValue(),
                a.getAcademicYearLabel(), a.getTerm(), a.isActive(), a.getCustomFields(),
                a.getCreatedAt(), a.getUpdatedAt());
    }
}
