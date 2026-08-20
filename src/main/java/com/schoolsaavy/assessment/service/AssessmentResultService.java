package com.schoolsaavy.assessment.service;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.fasterxml.jackson.databind.JsonNode;
import com.schoolsaavy.assessment.domain.Assessment;
import com.schoolsaavy.assessment.domain.AssessmentResult;
import com.schoolsaavy.assessment.domain.ResultStatus;
import com.schoolsaavy.assessment.repository.AssessmentResultRepository;
import com.schoolsaavy.common.exception.ApiExceptions;
import com.schoolsaavy.common.tenancy.TenantContext;
import com.schoolsaavy.identity.domain.Student;
import com.schoolsaavy.identity.domain.User;
import com.schoolsaavy.identity.repository.StudentRepository;
import com.schoolsaavy.identity.repository.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Assessment results — entry, bulk entry, and publishing. */
@Service
public class AssessmentResultService {

    private final AssessmentResultRepository resultRepository;
    private final AssessmentService assessmentService;
    private final StudentRepository studentRepository;
    private final UserRepository userRepository;

    public AssessmentResultService(AssessmentResultRepository resultRepository,
                                   AssessmentService assessmentService,
                                   StudentRepository studentRepository,
                                   UserRepository userRepository) {
        this.resultRepository = resultRepository;
        this.assessmentService = assessmentService;
        this.studentRepository = studentRepository;
        this.userRepository = userRepository;
    }

    @JsonPropertyOrder({"id", "assessment_id", "assessment_title", "subject_name",
            "student_id", "student_name", "admission_number", "marks_obtained", "total_marks",
            "percentage", "grade", "result_status", "remarks", "section_wise_marks",
            "is_absent", "absence_reason", "result_published_at", "published_by",
            "entered_by", "created_at", "updated_at"})
    public record ResultResponse(
            @JsonProperty("id") Long id,
            @JsonProperty("assessment_id") Long assessmentId,
            @JsonProperty("assessment_title") String assessmentTitle,
            @JsonProperty("subject_name") String subjectName,
            @JsonProperty("student_id") Long studentId,
            @JsonProperty("student_name") String studentName,
            @JsonProperty("admission_number") String admissionNumber,
            @JsonProperty("marks_obtained") BigDecimal marksObtained,
            @JsonProperty("total_marks") int totalMarks,
            @JsonProperty("percentage") BigDecimal percentage,
            @JsonProperty("grade") String grade,
            @JsonProperty("result_status") String resultStatus,
            @JsonProperty("remarks") String remarks,
            @JsonProperty("section_wise_marks") JsonNode sectionWiseMarks,
            @JsonProperty("is_absent") boolean absent,
            @JsonProperty("absence_reason") String absenceReason,
            @JsonProperty("result_published_at") Instant resultPublishedAt,
            @JsonProperty("published_by") Long publishedBy,
            @JsonProperty("entered_by") Long enteredBy,
            @JsonProperty("created_at") Instant createdAt,
            @JsonProperty("updated_at") Instant updatedAt
    ) {}

    /** One student's mark within an entry request. */
    public record ResultInput(
            Long studentId,
            BigDecimal marksObtained,
            String grade,
            String remarks,
            JsonNode sectionWiseMarks,
            Boolean absent,
            String absenceReason,
            String resultStatus
    ) {}

    // --- reads ---------------------------------------------------------------

    @Transactional(readOnly = true)
    public List<ResultResponse> forAssessment(Long assessmentId) {
        assessmentService.load(assessmentId);   // tenant guard
        return resultRepository.findByAssessmentIdOrderByStudentIdAsc(assessmentId)
                .stream().map(AssessmentResultService::toResponse).toList();
    }

    @Transactional(readOnly = true)
    public ResultResponse get(Long id) {
        Long schoolId = TenantContext.requireSchoolId();
        return resultRepository.findByIdForSchool(id, schoolId)
                .map(AssessmentResultService::toResponse)
                .orElseThrow(() -> new ApiExceptions.ResourceNotFound(
                        "App\\Models\\AssessmentResult", id));
    }

    /**
     * A student's results — <strong>published only</strong>.
     *
     * <p>Unpublished marks are deliberately invisible: a teacher entering results
     * over several sittings should not leak partial marks to parents.
     */
    @Transactional(readOnly = true)
    public List<ResultResponse> forStudent(Long studentId) {
        return resultRepository.findPublishedForStudent(studentId)
                .stream().map(AssessmentResultService::toResponse).toList();
    }

    @Transactional(readOnly = true)
    public List<ResultResponse> forStudentAndSubject(Long studentId, Long subjectId) {
        return resultRepository.findPublishedForStudentAndSubject(studentId, subjectId)
                .stream().map(AssessmentResultService::toResponse).toList();
    }

    // --- writes --------------------------------------------------------------

    /** Enters or updates one result. */
    @Transactional
    public ResultResponse upsert(Long assessmentId, Long enteredByUserId, ResultInput input) {
        Assessment assessment = assessmentService.load(assessmentId);
        User actor = requireUser(enteredByUserId);
        Student student = requireStudent(input.studentId(), assessment.getSchool().getId());

        AssessmentResult result = resultRepository
                .findByAssessmentIdAndStudentId(assessmentId, input.studentId())
                .orElseGet(AssessmentResult::new);

        applyInput(result, assessment, student, actor, input);
        return toResponse(resultRepository.save(result));
    }

    /**
     * Enters a whole class's results in one transaction.
     *
     * <p>All-or-nothing, and existing rows are loaded in a single query so marking
     * forty students is two round-trips rather than eighty.
     */
    @Transactional
    public List<ResultResponse> upsertBulk(Long assessmentId, Long enteredByUserId,
                                           List<ResultInput> inputs) {
        if (inputs == null || inputs.isEmpty()) {
            throw ApiExceptions.Validation.of("results", "The results field is required.");
        }

        Assessment assessment = assessmentService.load(assessmentId);
        User actor = requireUser(enteredByUserId);
        Long schoolId = assessment.getSchool().getId();

        List<Long> studentIds = inputs.stream().map(ResultInput::studentId).toList();

        var students = studentRepository.findAllById(studentIds).stream()
                .filter(s -> s.getSchool().getId().equals(schoolId))
                .collect(Collectors.toMap(Student::getId, Function.identity()));

        if (students.size() != studentIds.stream().distinct().count()) {
            throw new ApiExceptions.BusinessRule("Some students do not belong to your school");
        }

        var existing = resultRepository
                .findByAssessmentIdAndStudentIdIn(assessmentId, studentIds).stream()
                .collect(Collectors.toMap(r -> r.getStudent().getId(), Function.identity()));

        List<AssessmentResult> saved = new ArrayList<>(inputs.size());
        for (ResultInput input : inputs) {
            AssessmentResult result = existing.getOrDefault(input.studentId(), new AssessmentResult());
            applyInput(result, assessment, students.get(input.studentId()), actor, input);
            saved.add(resultRepository.save(result));
        }

        return saved.stream().map(AssessmentResultService::toResponse).toList();
    }

    /** Publishes a single result, independent of its assessment's status. */
    @Transactional
    public ResultResponse publish(Long id, Long userId) {
        Long schoolId = TenantContext.requireSchoolId();
        AssessmentResult result = resultRepository.findByIdForSchool(id, schoolId)
                .orElseThrow(() -> new ApiExceptions.ResourceNotFound(
                        "App\\Models\\AssessmentResult", id));

        if (!result.isPublished()) {
            // Re-publishing keeps the original timestamp: when a mark first became
            // visible is a fact, not something to overwrite.
            result.publish(requireUser(userId), Instant.now());
            resultRepository.save(result);
        }
        return toResponse(result);
    }

    @Transactional
    public ResultResponse update(Long id, Long userId, ResultInput input) {
        Long schoolId = TenantContext.requireSchoolId();
        AssessmentResult result = resultRepository.findByIdForSchool(id, schoolId)
                .orElseThrow(() -> new ApiExceptions.ResourceNotFound(
                        "App\\Models\\AssessmentResult", id));

        applyInput(result, result.getAssessment(), result.getStudent(),
                requireUser(userId), input);
        return toResponse(resultRepository.save(result));
    }

    @Transactional
    public void delete(Long id) {
        Long schoolId = TenantContext.requireSchoolId();
        AssessmentResult result = resultRepository.findByIdForSchool(id, schoolId)
                .orElseThrow(() -> new ApiExceptions.ResourceNotFound(
                        "App\\Models\\AssessmentResult", id));
        resultRepository.delete(result);
    }

    // --- helpers -------------------------------------------------------------

    private void applyInput(AssessmentResult result, Assessment assessment, Student student,
                            User actor, ResultInput input) {
        result.setAssessment(assessment);
        result.setStudent(student);

        boolean absent = Boolean.TRUE.equals(input.absent());
        result.setAbsent(absent);
        result.setAbsenceReason(input.absenceReason());

        // An absent student scores zero rather than null: marks_obtained is
        // NOT NULL, and the absent flag is what carries the meaning.
        BigDecimal marks = absent
                ? BigDecimal.ZERO
                : (input.marksObtained() != null ? input.marksObtained() : BigDecimal.ZERO);

        requireInRange(marks, assessment);
        result.setMarksObtained(marks);

        result.setGrade(input.grade());
        result.setRemarks(input.remarks());
        result.setSectionWiseMarks(input.sectionWiseMarks());

        // An explicit status is honoured (notably `exempted`); otherwise
        // recalculate() derives pass/fail from the threshold.
        if (input.resultStatus() != null) {
            result.setResultStatus(ResultStatus.fromValue(input.resultStatus()));
        }
        if (result.getEnteredBy() == null) {
            result.setEnteredBy(actor);
        }

        result.recalculate();
    }

    private static void requireInRange(BigDecimal marks, Assessment assessment) {
        if (marks.signum() < 0) {
            throw ApiExceptions.Validation.of("marks_obtained", "Marks obtained cannot be negative.");
        }
        if (marks.compareTo(BigDecimal.valueOf(assessment.getTotalMarks())) > 0) {
            throw ApiExceptions.Validation.of("marks_obtained",
                    "Marks obtained (" + marks.stripTrailingZeros().toPlainString()
                            + ") cannot exceed total marks (" + assessment.getTotalMarks() + ").");
        }
    }

    private User requireUser(Long userId) {
        if (userId == null) {
            throw new ApiExceptions.Unauthenticated("Authentication required to enter results.");
        }
        return userRepository.findById(userId)
                .orElseThrow(() -> new ApiExceptions.Unauthenticated("Authentication required to enter results."));
    }

    private Student requireStudent(Long id, Long schoolId) {
        Student s = studentRepository.findById(id)
                .orElseThrow(() -> ApiExceptions.Validation.of("student_id", "The selected student id is invalid."));
        if (!s.getSchool().getId().equals(schoolId)) {
            throw ApiExceptions.Validation.of("student_id", "The selected student id is invalid.");
        }
        return s;
    }

    static ResultResponse toResponse(AssessmentResult r) {
        Assessment a = r.getAssessment();
        Student s = r.getStudent();
        return new ResultResponse(
                r.getId(), a.getId(), a.getTitle(),
                a.getSubject() == null ? null : a.getSubject().getName(),
                s.getId(), s.getFullName(), s.getAdmissionNumber(),
                r.getMarksObtained(), a.getTotalMarks(), r.getPercentage(), r.getGrade(),
                r.getResultStatus() == null ? null : r.getResultStatus().getValue(),
                r.getRemarks(), r.getSectionWiseMarks(), r.isAbsent(), r.getAbsenceReason(),
                r.getResultPublishedAt(),
                r.getPublishedBy() == null ? null : r.getPublishedBy().getId(),
                r.getEnteredBy() == null ? null : r.getEnteredBy().getId(),
                r.getCreatedAt(), r.getUpdatedAt());
    }
}
