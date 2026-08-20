package com.schoolsaavy.promotion.service;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.schoolsaavy.academics.domain.AcademicYear;
import com.schoolsaavy.academics.domain.ClassRoom;
import com.schoolsaavy.academics.domain.ClassStudent;
import com.schoolsaavy.academics.repository.AcademicYearRepository;
import com.schoolsaavy.academics.repository.ClassStudentRepository;
import com.schoolsaavy.common.exception.ApiExceptions;
import com.schoolsaavy.common.tenancy.TenantContext;
import com.schoolsaavy.identity.domain.School;
import com.schoolsaavy.identity.domain.Student;
import com.schoolsaavy.identity.domain.User;
import com.schoolsaavy.identity.repository.SchoolRepository;
import com.schoolsaavy.identity.repository.StudentRepository;
import com.schoolsaavy.identity.repository.UserRepository;
import com.schoolsaavy.promotion.domain.ClassPromotionMapping;
import com.schoolsaavy.promotion.domain.PromotionCriteria;
import com.schoolsaavy.promotion.domain.PromotionStatus;
import com.schoolsaavy.promotion.domain.RemedialStatus;
import com.schoolsaavy.promotion.domain.StudentPromotion;
import com.schoolsaavy.promotion.repository.ClassPromotionMappingRepository;
import com.schoolsaavy.promotion.repository.PromotionCriteriaRepository;
import com.schoolsaavy.promotion.repository.StudentPerformanceQuery;
import com.schoolsaavy.promotion.repository.StudentPromotionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Evaluating students for promotion and recording the outcome.
 *
 * <p>The judgement itself is {@link PromotionRules}, a pure function with its own
 * tests. This class gathers the inputs, decides the destination class, and writes
 * the row.
 *
 * <h2>Where a promoted student goes</h2>
 * Three sources, in order of precedence:
 * <ol>
 *   <li>an explicit target supplied by the batch ({@code target_class_ids});</li>
 *   <li>the criteria row's own {@code to_class_id};</li>
 *   <li>{@code class_promotion_mappings} for the source class.</li>
 * </ol>
 * When none resolves, the student is left {@code pending} rather than promoted
 * into nothing — the source writes a promotion with a null destination, which then
 * cannot be applied and shows as promoted but unmoved (A51).
 */
@Service
public class PromotionService {

    private static final Logger log = LoggerFactory.getLogger(PromotionService.class);

    private final PromotionCriteriaRepository criteria;
    private final StudentPromotionRepository promotions;
    private final ClassPromotionMappingRepository mappings;
    private final StudentPerformanceQuery performance;
    private final ClassStudentRepository enrolments;
    private final StudentRepository students;
    private final AcademicYearRepository academicYears;
    private final SchoolRepository schools;
    private final UserRepository users;

    public PromotionService(PromotionCriteriaRepository criteria,
                            StudentPromotionRepository promotions,
                            ClassPromotionMappingRepository mappings,
                            StudentPerformanceQuery performance,
                            ClassStudentRepository enrolments,
                            StudentRepository students,
                            AcademicYearRepository academicYears,
                            SchoolRepository schools,
                            UserRepository users) {
        this.criteria = criteria;
        this.promotions = promotions;
        this.mappings = mappings;
        this.performance = performance;
        this.enrolments = enrolments;
        this.students = students;
        this.academicYears = academicYears;
        this.schools = schools;
        this.users = users;
    }

    // --- response shapes -----------------------------------------------------

    @JsonPropertyOrder({"id", "student_id", "student_name", "academic_year_id",
            "from_class_id", "from_class_name", "to_class_id", "to_class_name",
            "promotion_status", "attendance_percentage", "assignment_average",
            "assessment_average", "overall_score", "final_percentage",
            "attendance_criteria_met", "assignment_criteria_met",
            "assessment_criteria_met", "overall_criteria_met", "promotion_reason",
            "is_manual_override", "override_reason", "requires_remedial",
            "remedial_status", "evaluation_date", "approval_date",
            "created_at", "updated_at"})
    public record PromotionResponse(
            @JsonProperty("id") Long id,
            @JsonProperty("student_id") Long studentId,
            @JsonProperty("student_name") String studentName,
            @JsonProperty("academic_year_id") Long academicYearId,
            @JsonProperty("from_class_id") Long fromClassId,
            @JsonProperty("from_class_name") String fromClassName,
            @JsonProperty("to_class_id") Long toClassId,
            @JsonProperty("to_class_name") String toClassName,
            @JsonProperty("promotion_status") String promotionStatus,
            @JsonProperty("attendance_percentage") BigDecimal attendancePercentage,
            @JsonProperty("assignment_average") BigDecimal assignmentAverage,
            @JsonProperty("assessment_average") BigDecimal assessmentAverage,
            @JsonProperty("overall_score") BigDecimal overallScore,
            @JsonProperty("final_percentage") BigDecimal finalPercentage,
            @JsonProperty("attendance_criteria_met") boolean attendanceCriteriaMet,
            @JsonProperty("assignment_criteria_met") boolean assignmentCriteriaMet,
            @JsonProperty("assessment_criteria_met") boolean assessmentCriteriaMet,
            @JsonProperty("overall_criteria_met") boolean overallCriteriaMet,
            @JsonProperty("promotion_reason") String promotionReason,
            @JsonProperty("is_manual_override") boolean manualOverride,
            @JsonProperty("override_reason") String overrideReason,
            @JsonProperty("requires_remedial") boolean requiresRemedial,
            @JsonProperty("remedial_status") String remedialStatus,
            @JsonProperty("evaluation_date") LocalDateTime evaluationDate,
            @JsonProperty("approval_date") LocalDateTime approvalDate,
            @JsonProperty("created_at") Instant createdAt,
            @JsonProperty("updated_at") Instant updatedAt
    ) {}

    // --- evaluation ----------------------------------------------------------

    /**
     * Evaluates one student and records the outcome.
     *
     * <p>Idempotent in effect: re-evaluating updates the existing row for that
     * student and year, never adds a second verdict. A row already overridden by
     * hand is left alone — see {@link StudentPromotion#applyEvaluation}.
     */
    @Transactional
    public PromotionResponse evaluateStudent(Long studentId, Long academicYearId,
                                             Long evaluatorUserId, List<Long> targetClassIds) {
        Long schoolId = TenantContext.requireSchoolId();

        School school = schools.findById(schoolId)
                .orElseThrow(() -> new ApiExceptions.ResourceNotFound("School not found"));
        Student student = requireStudent(studentId, schoolId);
        AcademicYear year = requireAcademicYear(academicYearId, schoolId);

        ClassStudent enrolment = enrolments.findCurrentEnrollment(studentId)
                .orElseThrow(() -> new ApiExceptions.BusinessRule(
                        "Student has no active class enrolment and cannot be evaluated."));
        ClassRoom fromClass = enrolment.getClassRoom();

        PromotionCriteria rules = criteria
                .findForClass(schoolId, fromClass.getId(), academicYearId)
                .orElseThrow(() -> new ApiExceptions.BusinessRule(
                        "No active promotion criteria configured for class "
                                + fromClass.getName() + "."));

        PromotionRules.Performance actual = gatherPerformance(studentId, year);
        PromotionRules.Evaluation evaluation = rules.evaluate(actual);

        StudentPromotion promotion = promotions
                .findForStudentAndYear(studentId, academicYearId)
                .orElseGet(() -> {
                    StudentPromotion fresh = new StudentPromotion();
                    fresh.setSchool(school);
                    fresh.setStudent(student);
                    fresh.setAcademicYear(year);
                    return fresh;
                });

        promotion.setFromClass(fromClass);

        ClassRoom destination = resolveDestination(schoolId, fromClass, rules, targetClassIds);
        PromotionStatus status = statusFor(evaluation, rules, destination);

        boolean applied = promotion.applyEvaluation(evaluation, actual, status,
                evaluatorUserId == null ? null : users.getReferenceById(evaluatorUserId));

        if (!applied) {
            log.info("Promotion for student {} in year {} is manually overridden; left unchanged",
                    studentId, academicYearId);
            return toResponse(promotion);
        }

        // Only a decided, promotable outcome carries a destination. A failing
        // student stays where they are.
        promotion.setToClass(status == PromotionStatus.PROMOTED
                || status == PromotionStatus.CONDITIONALLY_PROMOTED ? destination : null);

        promotion.setCriteriaDetails(detailsOf(evaluation));

        boolean needsRemedial = !evaluation.eligibleForPromotion() && rules.isHasRemedialOption();
        promotion.setRequiresRemedial(needsRemedial);
        promotion.setRemedialStatus(needsRemedial ? RemedialStatus.PENDING : RemedialStatus.NOT_REQUIRED);
        promotion.setRemedialSubjects(needsRemedial ? rules.effectiveRemedialSubjects() : null);

        promotion.setParentMeetingRequired(
                rules.isRequireParentMeeting() && !evaluation.eligibleForPromotion());

        return toResponse(promotions.save(promotion));
    }

    /**
     * Decides the recorded status from the evaluation.
     *
     * <p>A student who fails but whose class allows conditional promotion — and for
     * whom a destination exists — is conditionally promoted rather than failed.
     * Without a destination there is nowhere to promote them to, so the outcome is
     * {@code pending} for a human to resolve (A51).
     */
    private static PromotionStatus statusFor(PromotionRules.Evaluation evaluation,
                                             PromotionCriteria rules,
                                             ClassRoom destination) {
        if (evaluation.eligibleForPromotion()) {
            return destination == null ? PromotionStatus.PENDING : PromotionStatus.PROMOTED;
        }
        if (rules.isAllowConditionalPromotion() && destination != null) {
            return PromotionStatus.CONDITIONALLY_PROMOTED;
        }
        return PromotionStatus.FAILED;
    }

    /**
     * Where a promoted student goes.
     *
     * <p>Explicit batch target, then the criteria's own target, then the mapping
     * table. Returns null when none resolves, which the caller turns into a pending
     * outcome rather than an unmovable promotion.
     */
    private ClassRoom resolveDestination(Long schoolId, ClassRoom fromClass,
                                         PromotionCriteria rules, List<Long> targetClassIds) {
        if (targetClassIds != null && !targetClassIds.isEmpty()) {
            // A batch naming several targets applies the first; distributing
            // students across sections is not something the source attempts.
            Optional<ClassRoom> explicit = mappings
                    .findDestinations(schoolId, fromClass.getId()).stream()
                    .map(ClassPromotionMapping::getToClass)
                    .filter(c -> targetClassIds.contains(c.getId()))
                    .findFirst();
            if (explicit.isPresent()) {
                return explicit.get();
            }
        }

        if (rules.getToClass() != null) {
            return rules.getToClass();
        }

        return mappings.findDestination(schoolId, fromClass.getId())
                .map(ClassPromotionMapping::getToClass)
                .orElse(null);
    }

    /**
     * The three performance figures.
     *
     * <p>A null attendance percentage — nothing recorded at all — is passed through
     * as null and treated as zero by {@code Performance}, matching the source's
     * {@code ?? 0}. Worth knowing: a student with no attendance records fails the
     * attendance criterion rather than being exempt from it.
     */
    private PromotionRules.Performance gatherPerformance(Long studentId, AcademicYear year) {
        return new PromotionRules.Performance(
                performance.attendancePercentage(studentId, year.getStartDate(), year.getEndDate()),
                performance.assignmentAverage(studentId, year.getId()),
                performance.assessmentAverage(studentId, year.getId()));
    }

    /** The {@code criteria_details} JSON, in the source's key order. */
    private static Map<String, Object> detailsOf(PromotionRules.Evaluation evaluation) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("attendance_met", evaluation.attendanceMet());
        details.put("assignment_met", evaluation.assignmentMet());
        details.put("assessment_met", evaluation.assessmentMet());
        details.put("overall_met", evaluation.overallMet());
        details.put("weighted_score", evaluation.weightedScore());
        details.put("grace_applicable", evaluation.graceApplicable());
        if (evaluation.scoreWithGrace() != null) {
            details.put("score_with_grace", evaluation.scoreWithGrace());
        }
        return details;
    }

    // --- overrides and reads -------------------------------------------------

    /**
     * Replaces an evaluated outcome by hand.
     *
     * <p>Marks the row overridden, which stops later evaluations reverting it. The
     * original computed figures are kept — the evidence for the automatic decision
     * is not erased by disagreeing with it.
     */
    @Transactional
    public PromotionResponse override(Long promotionId, String status, Long targetClassId,
                                      String reason, Long approverUserId) {
        Long schoolId = TenantContext.requireSchoolId();

        StudentPromotion promotion = promotions.findByIdAndSchoolId(promotionId, schoolId)
                .orElseThrow(() -> new ApiExceptions.ResourceNotFound(
                        "App\\Models\\StudentPromotion", promotionId));

        if (reason == null || reason.isBlank()) {
            // An override without a reason is unauditable, and this is a decision
            // about a child's year.
            throw ApiExceptions.Validation.of("override_reason",
                    "The override reason field is required.");
        }

        PromotionStatus target = PromotionStatus.fromValue(status);
        ClassRoom destination = targetClassId == null
                ? promotion.getToClass()
                : mappings.findDestinations(schoolId, promotion.getFromClass().getId()).stream()
                        .map(ClassPromotionMapping::getToClass)
                        .filter(c -> c.getId().equals(targetClassId))
                        .findFirst()
                        .orElseThrow(() -> ApiExceptions.Validation.of("to_class_id",
                                "The selected to class id is not a configured destination "
                                        + "for this student's class."));

        promotion.override(target, destination, reason,
                approverUserId == null ? null : users.getReferenceById(approverUserId));

        return toResponse(promotions.save(promotion));
    }

    @Transactional(readOnly = true)
    public Page<PromotionResponse> list(Long academicYearId, String status, Long classId,
                                        int page, int perPage) {
        Long schoolId = TenantContext.requireSchoolId();

        return promotions.search(schoolId, academicYearId,
                        status == null ? null : PromotionStatus.fromValue(status),
                        classId, PageRequest.of(page, perPage))
                .map(PromotionService::toResponse);
    }

    /** Counts per outcome for the statistics endpoint. */
    @Transactional(readOnly = true)
    public Map<String, Object> statistics(Long academicYearId) {
        Long schoolId = TenantContext.requireSchoolId();

        Map<PromotionStatus, Long> byStatus = new EnumMap<>(PromotionStatus.class);
        for (PromotionStatus status : PromotionStatus.values()) {
            byStatus.put(status, 0L);
        }
        promotions.countByStatus(schoolId, academicYearId)
                .forEach(row -> byStatus.put(row.getStatus(), row.getTotal()));

        long total = byStatus.values().stream().mapToLong(Long::longValue).sum();

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("total_students", total);
        payload.put("promoted", byStatus.get(PromotionStatus.PROMOTED));
        payload.put("conditionally_promoted", byStatus.get(PromotionStatus.CONDITIONALLY_PROMOTED));
        payload.put("failed", byStatus.get(PromotionStatus.FAILED));
        payload.put("pending", byStatus.get(PromotionStatus.PENDING));
        return payload;
    }

    // --- helpers -------------------------------------------------------------

    private Student requireStudent(Long id, Long schoolId) {
        Student student = students.findById(id)
                .orElseThrow(() -> ApiExceptions.Validation.of(
                        "student_id", "The selected student id is invalid."));
        if (!student.getSchool().getId().equals(schoolId)) {
            throw ApiExceptions.Validation.of("student_id", "The selected student id is invalid.");
        }
        return student;
    }

    private AcademicYear requireAcademicYear(Long id, Long schoolId) {
        AcademicYear year = academicYears.findById(id)
                .orElseThrow(() -> ApiExceptions.Validation.of(
                        "academic_year_id", "The selected academic year id is invalid."));
        if (!year.getSchool().getId().equals(schoolId)) {
            throw ApiExceptions.Validation.of(
                    "academic_year_id", "The selected academic year id is invalid.");
        }
        return year;
    }

    private static PromotionResponse toResponse(StudentPromotion p) {
        return new PromotionResponse(
                p.getId(),
                p.getStudent().getId(), p.getStudent().getFullName(),
                p.getAcademicYear().getId(),
                p.getFromClass().getId(), p.getFromClass().getName(),
                p.getToClass() == null ? null : p.getToClass().getId(),
                p.getToClass() == null ? null : p.getToClass().getName(),
                p.getPromotionStatus() == null ? null : p.getPromotionStatus().getValue(),
                p.getAttendancePercentage(), p.getAssignmentAverage(), p.getAssessmentAverage(),
                p.getOverallScore(), p.getFinalPercentage(),
                p.isAttendanceCriteriaMet(), p.isAssignmentCriteriaMet(),
                p.isAssessmentCriteriaMet(), p.isOverallCriteriaMet(),
                p.getPromotionReason(), p.isManualOverride(), p.getOverrideReason(),
                p.isRequiresRemedial(),
                p.getRemedialStatus() == null ? null : p.getRemedialStatus().getValue(),
                p.getEvaluationDate(), p.getApprovalDate(),
                p.getCreatedAt(), p.getUpdatedAt());
    }
}
