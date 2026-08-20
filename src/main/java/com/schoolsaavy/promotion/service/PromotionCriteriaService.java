package com.schoolsaavy.promotion.service;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.schoolsaavy.academics.domain.AcademicYear;
import com.schoolsaavy.academics.repository.AcademicYearRepository;
import com.schoolsaavy.academics.repository.ClassRoomRepository;
import com.schoolsaavy.common.exception.ApiExceptions;
import com.schoolsaavy.common.tenancy.TenantContext;
import com.schoolsaavy.identity.repository.SchoolRepository;
import com.schoolsaavy.promotion.domain.PromotionCriteria;
import com.schoolsaavy.promotion.repository.PromotionCriteriaRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Configuring what it takes to pass a class.
 *
 * <p>These rows decide whether children repeat a year, so writing one is worth
 * validating properly — more so than the source does, which accepts weightings
 * that do not sum to 100 and thresholds outside 0–100 without comment.
 */
@Service
public class PromotionCriteriaService {

    private final PromotionCriteriaRepository criteria;
    private final ClassRoomRepository classes;
    private final AcademicYearRepository academicYears;
    private final SchoolRepository schools;

    public PromotionCriteriaService(PromotionCriteriaRepository criteria,
                                    ClassRoomRepository classes,
                                    AcademicYearRepository academicYears,
                                    SchoolRepository schools) {
        this.criteria = criteria;
        this.classes = classes;
        this.academicYears = academicYears;
        this.schools = schools;
    }

    @JsonPropertyOrder({"id", "school_id", "from_class_id", "from_class_name",
            "to_class_id", "to_class_name", "academic_year_id",
            "minimum_attendance_percentage", "minimum_assignment_average",
            "minimum_assessment_average", "minimum_overall_percentage",
            "promotion_weightages", "weightages_sum_to_100",
            "minimum_attendance_days", "maximum_disciplinary_actions",
            "require_parent_meeting", "grace_marks_allowed",
            "allow_conditional_promotion", "has_remedial_option", "remedial_subjects",
            "is_active", "created_at", "updated_at"})
    public record CriteriaResponse(
            @JsonProperty("id") Long id,
            @JsonProperty("school_id") Long schoolId,
            @JsonProperty("from_class_id") Long fromClassId,
            @JsonProperty("from_class_name") String fromClassName,
            @JsonProperty("to_class_id") Long toClassId,
            @JsonProperty("to_class_name") String toClassName,
            @JsonProperty("academic_year_id") Long academicYearId,
            @JsonProperty("minimum_attendance_percentage") BigDecimal minimumAttendancePercentage,
            @JsonProperty("minimum_assignment_average") BigDecimal minimumAssignmentAverage,
            @JsonProperty("minimum_assessment_average") BigDecimal minimumAssessmentAverage,
            @JsonProperty("minimum_overall_percentage") BigDecimal minimumOverallPercentage,
            @JsonProperty("promotion_weightages") Map<String, BigDecimal> promotionWeightages,
            @JsonProperty("weightages_sum_to_100") boolean weightagesSumTo100,
            @JsonProperty("minimum_attendance_days") Integer minimumAttendanceDays,
            @JsonProperty("maximum_disciplinary_actions") int maximumDisciplinaryActions,
            @JsonProperty("require_parent_meeting") boolean requireParentMeeting,
            @JsonProperty("grace_marks_allowed") BigDecimal graceMarksAllowed,
            @JsonProperty("allow_conditional_promotion") boolean allowConditionalPromotion,
            @JsonProperty("has_remedial_option") boolean hasRemedialOption,
            @JsonProperty("remedial_subjects") List<Long> remedialSubjects,
            @JsonProperty("is_active") boolean active,
            @JsonProperty("created_at") Instant createdAt,
            @JsonProperty("updated_at") Instant updatedAt
    ) {}

    public record CriteriaInput(
            Long fromClassId, Long toClassId, Long academicYearId,
            BigDecimal minimumAttendancePercentage,
            BigDecimal minimumAssignmentAverage,
            BigDecimal minimumAssessmentAverage,
            BigDecimal minimumOverallPercentage,
            Map<String, BigDecimal> promotionWeightages,
            Integer minimumAttendanceDays,
            Integer maximumDisciplinaryActions,
            Boolean requireParentMeeting,
            BigDecimal graceMarksAllowed,
            Boolean allowConditionalPromotion,
            Boolean hasRemedialOption,
            List<Long> remedialSubjects,
            Boolean active
    ) {}

    @Transactional(readOnly = true)
    public Page<CriteriaResponse> list(Long academicYearId, int page, int perPage) {
        Long schoolId = TenantContext.requireSchoolId();
        return criteria.findForYear(schoolId, academicYearId, PageRequest.of(page, perPage))
                .map(PromotionCriteriaService::toResponse);
    }

    @Transactional(readOnly = true)
    public CriteriaResponse get(Long id) {
        Long schoolId = TenantContext.requireSchoolId();
        return toResponse(criteria.findByIdAndSchoolId(id, schoolId)
                .orElseThrow(() -> new ApiExceptions.ResourceNotFound(
                        "App\\Models\\PromotionCriteria", id)));
    }

    /**
     * Creates or replaces the criteria for a class in a year.
     *
     * <p>An upsert on {@code (school_id, from_class_id, academic_year_id)}, which is
     * unique — a plain insert would fail the second time an admin adjusts a class's
     * thresholds.
     */
    @Transactional
    public CriteriaResponse save(CriteriaInput input) {
        Long schoolId = TenantContext.requireSchoolId();

        AcademicYear year = academicYears.findById(input.academicYearId())
                .filter(y -> y.getSchool().getId().equals(schoolId))
                .orElseThrow(() -> ApiExceptions.Validation.of(
                        "academic_year_id", "The selected academic year id is invalid."));

        var fromClass = classes.findByIdAndSchoolId(input.fromClassId(), schoolId)
                .orElseThrow(() -> ApiExceptions.Validation.of(
                        "from_class_id", "The selected from class id is invalid."));

        validate(input);

        PromotionCriteria record = criteria
                .findForClass(schoolId, input.fromClassId(), input.academicYearId())
                .orElseGet(() -> {
                    PromotionCriteria fresh = new PromotionCriteria();
                    fresh.setSchool(schools.getReferenceById(schoolId));
                    fresh.setFromClass(fromClass);
                    fresh.setAcademicYear(year);
                    return fresh;
                });

        if (input.toClassId() != null) {
            record.setToClass(classes.findByIdAndSchoolId(input.toClassId(), schoolId)
                    .orElseThrow(() -> ApiExceptions.Validation.of(
                            "to_class_id", "The selected to class id is invalid.")));
        }

        apply(record, input);
        return toResponse(criteria.save(record));
    }

    /**
     * Deactivates rather than deletes.
     *
     * <p>An existing {@code student_promotions} row records the verdict but not the
     * rule that produced it, so removing the criteria would make past decisions
     * unexplainable. Deactivating stops it applying to future runs —
     * {@code findForClass} filters on {@code is_active} — while keeping the record.
     */
    @Transactional
    public void deactivate(Long id) {
        Long schoolId = TenantContext.requireSchoolId();
        PromotionCriteria record = criteria.findByIdAndSchoolId(id, schoolId)
                .orElseThrow(() -> new ApiExceptions.ResourceNotFound(
                        "App\\Models\\PromotionCriteria", id));

        record.setActive(false);
        criteria.save(record);
    }

    // --- validation ----------------------------------------------------------

    /**
     * Checks the thresholds and weightings are usable.
     *
     * <p>More than the source does. It accepts weightings summing to anything
     * (A44) and thresholds outside 0–100, both of which produce evaluations nobody
     * can explain — a student "failing" a 150% overall requirement, say. Refusing
     * at configuration time is far kinder than discovering it in a batch run
     * across the whole school.
     */
    private static void validate(CriteriaInput input) {
        requirePercentage(input.minimumAttendancePercentage(), "minimum_attendance_percentage");
        requirePercentage(input.minimumAssignmentAverage(), "minimum_assignment_average");
        requirePercentage(input.minimumAssessmentAverage(), "minimum_assessment_average");
        requirePercentage(input.minimumOverallPercentage(), "minimum_overall_percentage");
        requirePercentage(input.graceMarksAllowed(), "grace_marks_allowed");

        if (input.minimumAttendanceDays() != null && input.minimumAttendanceDays() < 0) {
            throw ApiExceptions.Validation.of("minimum_attendance_days",
                    "The minimum attendance days must be at least 0.");
        }

        Map<String, BigDecimal> weightings = input.promotionWeightages();
        if (weightings == null || weightings.isEmpty()) {
            return;   // the 20/40/40 defaults apply
        }

        for (var entry : weightings.entrySet()) {
            if (entry.getValue() == null || entry.getValue().signum() < 0) {
                throw ApiExceptions.Validation.of("promotion_weightages",
                        "Weighting for " + entry.getKey() + " must be at least 0.");
            }
        }

        BigDecimal sum = weightings.values().stream()
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        if (sum.compareTo(new BigDecimal("100")) != 0) {
            // The source has validateWeightages() for exactly this and never calls
            // it. Called here.
            throw ApiExceptions.Validation.of("promotion_weightages",
                    "Weightings must add up to 100; they currently add up to " + sum + ".");
        }
    }

    private static void requirePercentage(BigDecimal value, String field) {
        if (value == null) {
            return;   // the column default applies
        }
        if (value.signum() < 0 || value.compareTo(new BigDecimal("100")) > 0) {
            throw ApiExceptions.Validation.of(field,
                    "The " + field.replace('_', ' ') + " must be between 0 and 100.");
        }
    }

    private static void apply(PromotionCriteria record, CriteriaInput input) {
        if (input.minimumAttendancePercentage() != null) {
            record.setMinimumAttendancePercentage(input.minimumAttendancePercentage());
        }
        if (input.minimumAssignmentAverage() != null) {
            record.setMinimumAssignmentAverage(input.minimumAssignmentAverage());
        }
        if (input.minimumAssessmentAverage() != null) {
            record.setMinimumAssessmentAverage(input.minimumAssessmentAverage());
        }
        if (input.minimumOverallPercentage() != null) {
            record.setMinimumOverallPercentage(input.minimumOverallPercentage());
        }
        if (input.promotionWeightages() != null) {
            record.setPromotionWeightages(input.promotionWeightages());
        }
        if (input.minimumAttendanceDays() != null) {
            record.setMinimumAttendanceDays(input.minimumAttendanceDays());
        }
        if (input.maximumDisciplinaryActions() != null) {
            record.setMaximumDisciplinaryActions(input.maximumDisciplinaryActions());
        }
        if (input.requireParentMeeting() != null) {
            record.setRequireParentMeeting(input.requireParentMeeting());
        }
        if (input.graceMarksAllowed() != null) {
            record.setGraceMarksAllowed(input.graceMarksAllowed());
        }
        if (input.allowConditionalPromotion() != null) {
            record.setAllowConditionalPromotion(input.allowConditionalPromotion());
        }
        if (input.hasRemedialOption() != null) {
            record.setHasRemedialOption(input.hasRemedialOption());
        }
        if (input.remedialSubjects() != null) {
            record.setRemedialSubjects(input.remedialSubjects());
        }
        if (input.active() != null) {
            record.setActive(input.active());
        }
    }

    private static CriteriaResponse toResponse(PromotionCriteria c) {
        Map<String, BigDecimal> weightings = c.getPromotionWeightages() == null
                ? new LinkedHashMap<>()
                : c.getPromotionWeightages();

        return new CriteriaResponse(
                c.getId(), c.getSchool().getId(),
                c.getFromClass().getId(), c.getFromClass().getName(),
                c.getToClass() == null ? null : c.getToClass().getId(),
                c.getToClass() == null ? null : c.getToClass().getName(),
                c.getAcademicYear().getId(),
                c.getMinimumAttendancePercentage(), c.getMinimumAssignmentAverage(),
                c.getMinimumAssessmentAverage(), c.getMinimumOverallPercentage(),
                c.getPromotionWeightages(),
                // Surfaced so an admin can see a misconfiguration on an existing
                // row, not only be stopped from creating a new one (A44).
                c.weightings().sumsTo100(),
                c.getMinimumAttendanceDays(), c.getMaximumDisciplinaryActions(),
                c.isRequireParentMeeting(), c.getGraceMarksAllowed(),
                c.isAllowConditionalPromotion(), c.isHasRemedialOption(),
                c.getRemedialSubjects(), c.isActive(),
                c.getCreatedAt(), c.getUpdatedAt());
    }
}
