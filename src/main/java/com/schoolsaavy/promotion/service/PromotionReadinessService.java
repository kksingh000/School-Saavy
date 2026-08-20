package com.schoolsaavy.promotion.service;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.schoolsaavy.academics.domain.AcademicYear;
import com.schoolsaavy.academics.repository.AcademicYearRepository;
import com.schoolsaavy.academics.repository.ClassRoomRepository;
import com.schoolsaavy.academics.repository.ClassStudentRepository;
import com.schoolsaavy.common.exception.ApiExceptions;
import com.schoolsaavy.common.tenancy.TenantContext;
import com.schoolsaavy.promotion.domain.PromotionStatus;
import com.schoolsaavy.promotion.domain.StudentPromotion;
import com.schoolsaavy.promotion.repository.ClassPromotionMappingRepository;
import com.schoolsaavy.promotion.repository.PromotionCriteriaRepository;
import com.schoolsaavy.promotion.repository.StudentPromotionRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Pre-flight checks before a school runs its promotions.
 *
 * <p>Promotion moves every child in the school at once and is awkward to undo, so
 * the point of these endpoints is to surface what is misconfigured <em>before</em>
 * anyone presses the button.
 */
@Service
public class PromotionReadinessService {

    private final AcademicYearRepository academicYears;
    private final PromotionCriteriaRepository criteria;
    private final StudentPromotionRepository promotions;
    private final ClassPromotionMappingRepository mappings;
    private final ClassRoomRepository classes;
    private final ClassStudentRepository enrolments;

    public PromotionReadinessService(AcademicYearRepository academicYears,
                                     PromotionCriteriaRepository criteria,
                                     StudentPromotionRepository promotions,
                                     ClassPromotionMappingRepository mappings,
                                     ClassRoomRepository classes,
                                     ClassStudentRepository enrolments) {
        this.academicYears = academicYears;
        this.criteria = criteria;
        this.promotions = promotions;
        this.mappings = mappings;
        this.classes = classes;
        this.enrolments = enrolments;
    }

    @JsonPropertyOrder({"is_ready", "checks", "errors", "warnings", "suggestions", "statistics"})
    public record Readiness(
            @JsonProperty("is_ready") boolean ready,
            @JsonProperty("checks") Map<String, Boolean> checks,
            @JsonProperty("errors") List<String> errors,
            @JsonProperty("warnings") List<String> warnings,
            @JsonProperty("suggestions") List<String> suggestions,
            @JsonProperty("statistics") Map<String, Object> statistics
    ) {}

    /**
     * The four checks that must pass for a school to be ready.
     *
     * <p>The others are advisory: a missing class target is a warning, because a
     * batch can supply targets explicitly.
     */
    private static final List<String> CRITICAL_CHECKS = List.of(
            "current_year_status", "next_year_exists", "criteria_defined", "students_enrolled");

    /**
     * Runs every readiness check.
     *
     * <p>Key order and names match the source's array literal, since the admin UI
     * renders the checks by key.
     */
    @Transactional(readOnly = true)
    public Readiness check(Long academicYearId) {
        Long schoolId = TenantContext.requireSchoolId();

        Map<String, Boolean> checks = new LinkedHashMap<>();
        checks.put("current_year_status", false);
        checks.put("promotion_period_active", false);
        checks.put("next_year_exists", false);
        checks.put("criteria_defined", false);
        checks.put("no_pending_evaluations", false);
        checks.put("classes_have_targets", false);
        checks.put("students_enrolled", false);

        List<String> errors = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        List<String> suggestions = new ArrayList<>();
        Map<String, Object> statistics = new LinkedHashMap<>();

        AcademicYear year = academicYears.findById(academicYearId)
                .filter(y -> y.getSchool().getId().equals(schoolId))
                .orElse(null);

        if (year == null) {
            errors.add("Academic year not found");
            return new Readiness(false, checks, errors, warnings, suggestions, statistics);
        }
        checks.put("current_year_status", true);

        // --- the next year must exist to promote into ------------------------
        boolean hasNextYear = academicYears.existsLaterYear(schoolId, year.getEndDate());
        checks.put("next_year_exists", hasNextYear);
        if (!hasNextYear) {
            errors.add("No academic year follows this one; there is nowhere to promote students to");
            suggestions.add("Create the next academic year before running promotions");
        }

        // --- criteria ---------------------------------------------------------
        long classCount = classes.findBySchoolIdAndActiveTrueOrderByGradeLevelAscNameAsc(schoolId).size();
        long criteriaCount = criteria.countActiveForYear(schoolId, academicYearId);

        checks.put("criteria_defined", criteriaCount > 0);
        if (criteriaCount == 0) {
            errors.add("No promotion criteria are configured for this academic year");
            suggestions.add("Define promotion criteria for each class before evaluating");
        } else if (criteriaCount < classCount) {
            warnings.add("Only " + criteriaCount + " of " + classCount
                    + " classes have promotion criteria; students in the rest cannot be evaluated");
        }

        // --- students ---------------------------------------------------------
        long enrolledStudents = enrolments.findActiveStudentIdsForSchool(schoolId).size();
        checks.put("students_enrolled", enrolledStudents > 0);
        if (enrolledStudents == 0) {
            errors.add("No students are actively enrolled; there is nothing to promote");
        }

        // --- class destinations ----------------------------------------------
        long mappedClasses = mappings.findActiveForSchool(schoolId).stream()
                .map(m -> m.getFromClass().getId())
                .distinct()
                .count();

        checks.put("classes_have_targets", classCount > 0 && mappedClasses >= classCount);
        if (mappedClasses < classCount) {
            // A warning rather than an error: a batch can name targets explicitly,
            // and the final class in a school legitimately has nowhere to go.
            warnings.add(mappedClasses + " of " + classCount
                    + " classes have a promotion destination configured");
            suggestions.add("Configure class promotion mappings, or supply target classes "
                    + "when starting the batch");
        }

        // --- prior evaluations -------------------------------------------------
        long alreadyEvaluated = promotions
                .countBySchoolIdAndAcademicYearIdAndDeletedAtIsNull(schoolId, academicYearId);

        checks.put("no_pending_evaluations", alreadyEvaluated == 0);
        if (alreadyEvaluated > 0) {
            warnings.add(alreadyEvaluated + " promotion record(s) already exist for this year; "
                    + "re-evaluating will update them");
        }

        // --- promotion period --------------------------------------------------
        // The source checks a promotion-period flag on the academic year. There is
        // no such column in the schema, so this reports on the year being current
        // instead — the nearest true statement rather than a hard-coded pass.
        checks.put("promotion_period_active", year.isCurrent());
        if (!year.isCurrent()) {
            warnings.add("This is not the school's current academic year");
        }

        statistics.put("total_classes", classCount);
        statistics.put("classes_with_criteria", criteriaCount);
        statistics.put("classes_with_targets", mappedClasses);
        statistics.put("enrolled_students", enrolledStudents);
        statistics.put("existing_promotion_records", alreadyEvaluated);

        boolean ready = CRITICAL_CHECKS.stream().allMatch(checks::get) && errors.isEmpty();

        return new Readiness(ready, checks, List.copyOf(errors), List.copyOf(warnings),
                List.copyOf(suggestions), statistics);
    }

    // --- data consistency ----------------------------------------------------

    /**
     * Looks for promotion data that contradicts itself.
     *
     * <h2>A56 — three of the four checks were never implemented</h2>
     * {@code validateDataConsistency()} declares four issue categories and
     * populates <b>one</b>. {@code missing_target_years}, {@code orphaned_promotions}
     * and {@code duplicate_enrollments} are initialised to empty arrays and never
     * touched, so the endpoint reports a clean bill of health for three problems it
     * never looks for — which is worse than not offering the check at all.
     *
     * <p>All four are implemented here. The category names say exactly what to look
     * for, so the intent is not in doubt.
     */
    @Transactional(readOnly = true)
    public Map<String, Object> consistency(Long academicYearId) {
        Long schoolId = TenantContext.requireSchoolId();

        Map<String, Object> issues = new LinkedHashMap<>();
        issues.put("same_year_promotions", sameYearPromotions(schoolId, academicYearId));
        issues.put("missing_target_years", missingTargets(schoolId, academicYearId));
        issues.put("orphaned_promotions", orphanedPromotions(schoolId, academicYearId));
        issues.put("duplicate_enrollments", duplicateEnrolments(schoolId));
        return issues;
    }

    /**
     * Students recorded as promoted who are still enrolled in the year they were
     * promoted out of.
     *
     * <p>The one check the source implements. It means the promotion was decided
     * but never applied, or was applied and then reversed by hand.
     */
    private List<Map<String, Object>> sameYearPromotions(Long schoolId, Long academicYearId) {
        List<Map<String, Object>> found = new ArrayList<>();

        for (StudentPromotion promotion : promotions.findApplicable(schoolId, academicYearId)) {
            boolean stillInOldClass = enrolments
                    .findCurrentEnrollment(promotion.getStudent().getId())
                    .map(e -> e.getClassRoom().getId().equals(promotion.getFromClass().getId()))
                    .orElse(false);

            if (stillInOldClass) {
                Map<String, Object> issue = new LinkedHashMap<>();
                issue.put("student_id", promotion.getStudent().getId());
                issue.put("student_name", promotion.getStudent().getFullName());
                issue.put("from_class", promotion.getFromClass().getName());
                issue.put("to_class", promotion.getToClass() == null
                        ? "No target" : promotion.getToClass().getName());
                issue.put("promotion_id", promotion.getId());
                found.add(issue);
            }
        }
        return found;
    }

    /**
     * Promotions decided as promotable but carrying no destination.
     *
     * <p>These cannot be applied. The port records such students as {@code pending}
     * instead (A51/D-053), so this finds rows written by the PHP application before
     * cutover.
     */
    private List<Map<String, Object>> missingTargets(Long schoolId, Long academicYearId) {
        List<Map<String, Object>> found = new ArrayList<>();

        var page = promotions.search(schoolId, academicYearId, null, null,
                PageRequest.of(0, Integer.MAX_VALUE));

        for (StudentPromotion promotion : page) {
            boolean promotable = promotion.getPromotionStatus() == PromotionStatus.PROMOTED
                    || promotion.getPromotionStatus() == PromotionStatus.CONDITIONALLY_PROMOTED;

            if (promotable && promotion.getToClass() == null) {
                Map<String, Object> issue = new LinkedHashMap<>();
                issue.put("promotion_id", promotion.getId());
                issue.put("student_id", promotion.getStudent().getId());
                issue.put("student_name", promotion.getStudent().getFullName());
                issue.put("from_class", promotion.getFromClass().getName());
                issue.put("promotion_status", promotion.getPromotionStatus().getValue());
                issue.put("reason", "Marked promotable but has no destination class");
                found.add(issue);
            }
        }
        return found;
    }

    /**
     * Promotion records for students who are no longer enrolled anywhere.
     *
     * <p>A student who left the school after being evaluated. Harmless, but it
     * explains a batch whose promoted count exceeds the students who actually
     * moved.
     */
    private List<Map<String, Object>> orphanedPromotions(Long schoolId, Long academicYearId) {
        List<Map<String, Object>> found = new ArrayList<>();

        var page = promotions.search(schoolId, academicYearId, null, null,
                PageRequest.of(0, Integer.MAX_VALUE));

        for (StudentPromotion promotion : page) {
            boolean enrolled = enrolments
                    .findCurrentEnrollment(promotion.getStudent().getId())
                    .isPresent();

            if (!enrolled) {
                Map<String, Object> issue = new LinkedHashMap<>();
                issue.put("promotion_id", promotion.getId());
                issue.put("student_id", promotion.getStudent().getId());
                issue.put("student_name", promotion.getStudent().getFullName());
                issue.put("reason", "Student has no active enrolment");
                found.add(issue);
            }
        }
        return found;
    }

    /**
     * Students actively enrolled in more than one class at once.
     *
     * <p>Nothing in the schema prevents it, and it makes "the student's class"
     * ambiguous — which is exactly what promotion depends on. Worth surfacing
     * before a run rather than discovering it in the results.
     */
    private List<Map<String, Object>> duplicateEnrolments(Long schoolId) {
        List<Map<String, Object>> found = new ArrayList<>();

        for (var row : enrolments.findStudentsWithMultipleActiveEnrolments(schoolId)) {
            Map<String, Object> issue = new LinkedHashMap<>();
            issue.put("student_id", row.getStudentId());
            issue.put("active_enrolments", row.getEnrolmentCount());
            issue.put("reason", "Student is actively enrolled in more than one class");
            found.add(issue);
        }
        return found;
    }
}
