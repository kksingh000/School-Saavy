package com.schoolsaavy.promotion.domain;

import com.schoolsaavy.academics.domain.AcademicYear;
import com.schoolsaavy.academics.domain.ClassRoom;
import com.schoolsaavy.common.persistence.SoftDeletableEntity;
import com.schoolsaavy.identity.domain.School;
import com.schoolsaavy.promotion.service.PromotionRules;
import io.hypersistence.utils.hibernate.type.json.JsonType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * {@code promotion_criteria} — the bar a class must clear to move up.
 *
 * <p>Unique on {@code (school_id, from_class_id, academic_year_id)}: one rule set
 * per class per year.
 *
 * <p>{@code to_class_id} is nullable and {@code ON DELETE SET NULL}. A criteria row
 * with no target class describes what it takes to pass without saying where the
 * student goes — the batch supplies that instead, via
 * {@link ClassPromotionMapping} or an explicit target.
 */
@Entity
@Table(name = "promotion_criteria")
public class PromotionCriteria extends SoftDeletableEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "school_id", nullable = false)
    private School school;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "from_class_id", nullable = false)
    private ClassRoom fromClass;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "to_class_id")
    private ClassRoom toClass;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "academic_year_id", nullable = false)
    private AcademicYear academicYear;

    @Column(name = "minimum_attendance_percentage", nullable = false, precision = 5, scale = 2)
    private BigDecimal minimumAttendancePercentage = new BigDecimal("75.00");

    @Column(name = "minimum_assignment_average", nullable = false, precision = 5, scale = 2)
    private BigDecimal minimumAssignmentAverage = new BigDecimal("50.00");

    @Column(name = "minimum_assessment_average", nullable = false, precision = 5, scale = 2)
    private BigDecimal minimumAssessmentAverage = new BigDecimal("50.00");

    @Column(name = "minimum_overall_percentage", nullable = false, precision = 5, scale = 2)
    private BigDecimal minimumOverallPercentage = new BigDecimal("50.00");

    /**
     * How the three components are weighted, e.g.
     * {@code {"attendance": 20, "assignments": 40, "assessments": 40}}.
     *
     * <p>Null means the defaults apply. <b>Not validated on write</b> — see A44 in
     * {@link PromotionRules}.
     */
    @org.hibernate.annotations.Type(JsonType.class)
    @Column(name = "promotion_weightages", columnDefinition = "json")
    private Map<String, BigDecimal> promotionWeightages;

    /**
     * An absolute attendance-day requirement alongside the percentage.
     *
     * <p>Stored and exposed, but <b>never evaluated</b>: {@code evaluateStudent()}
     * checks the percentage only. Recorded as A46 — a school setting it will find
     * it silently ignored.
     */
    @Column(name = "minimum_attendance_days")
    private Integer minimumAttendanceDays;

    /**
     * A disciplinary-action ceiling.
     *
     * <p>Also never evaluated, and there is no disciplinary-actions table for it to
     * consult. Part of A46.
     */
    @Column(name = "maximum_disciplinary_actions", nullable = false)
    private int maximumDisciplinaryActions = 5;

    @Column(name = "require_parent_meeting", nullable = false)
    private boolean requireParentMeeting;

    @Column(name = "grace_marks_allowed", nullable = false, precision = 5, scale = 2)
    private BigDecimal graceMarksAllowed = new BigDecimal("5.00");

    @Column(name = "allow_conditional_promotion", nullable = false)
    private boolean allowConditionalPromotion = true;

    @Column(name = "has_remedial_option", nullable = false)
    private boolean hasRemedialOption = true;

    @org.hibernate.annotations.Type(JsonType.class)
    @Column(name = "remedial_subjects", columnDefinition = "json")
    private List<Long> remedialSubjects;

    @Column(name = "is_active", nullable = false)
    private boolean active = true;

    public PromotionCriteria() {
    }

    // --- behaviour -----------------------------------------------------------

    /**
     * The weightings to apply, falling back to 20/40/40.
     *
     * <p>Missing keys fall back individually, so a partial JSON object does not
     * zero out the components it omits.
     */
    public PromotionRules.Weightings weightings() {
        PromotionRules.Weightings defaults = PromotionRules.Weightings.defaults();
        if (promotionWeightages == null || promotionWeightages.isEmpty()) {
            return defaults;
        }
        return new PromotionRules.Weightings(
                promotionWeightages.getOrDefault("attendance", defaults.attendance()),
                promotionWeightages.getOrDefault("assignments", defaults.assignments()),
                promotionWeightages.getOrDefault("assessments", defaults.assessments()));
    }

    /** The thresholds, in the shape the evaluator wants. */
    public PromotionRules.Thresholds thresholds() {
        return new PromotionRules.Thresholds(
                minimumAttendancePercentage,
                minimumAssignmentAverage,
                minimumAssessmentAverage,
                minimumOverallPercentage,
                graceMarksAllowed);
    }

    /** Evaluates a student's performance against this criteria row. */
    public PromotionRules.Evaluation evaluate(PromotionRules.Performance performance) {
        return PromotionRules.evaluate(performance, thresholds(), weightings());
    }

    /**
     * Subjects a failing student may take remedially.
     *
     * <p>Empty when the option is off, matching {@code getRemedialSubjects()}.
     */
    public List<Long> effectiveRemedialSubjects() {
        if (!hasRemedialOption || remedialSubjects == null) {
            return List.of();
        }
        return remedialSubjects;
    }

    // --- accessors -----------------------------------------------------------

    public School getSchool() { return school; }

    public void setSchool(School school) { this.school = school; }

    public ClassRoom getFromClass() { return fromClass; }

    public void setFromClass(ClassRoom fromClass) { this.fromClass = fromClass; }

    public ClassRoom getToClass() { return toClass; }

    public void setToClass(ClassRoom toClass) { this.toClass = toClass; }

    public AcademicYear getAcademicYear() { return academicYear; }

    public void setAcademicYear(AcademicYear academicYear) { this.academicYear = academicYear; }

    public BigDecimal getMinimumAttendancePercentage() { return minimumAttendancePercentage; }

    public void setMinimumAttendancePercentage(BigDecimal value) {
        this.minimumAttendancePercentage = value;
    }

    public BigDecimal getMinimumAssignmentAverage() { return minimumAssignmentAverage; }

    public void setMinimumAssignmentAverage(BigDecimal value) {
        this.minimumAssignmentAverage = value;
    }

    public BigDecimal getMinimumAssessmentAverage() { return minimumAssessmentAverage; }

    public void setMinimumAssessmentAverage(BigDecimal value) {
        this.minimumAssessmentAverage = value;
    }

    public BigDecimal getMinimumOverallPercentage() { return minimumOverallPercentage; }

    public void setMinimumOverallPercentage(BigDecimal value) {
        this.minimumOverallPercentage = value;
    }

    public Map<String, BigDecimal> getPromotionWeightages() { return promotionWeightages; }

    public void setPromotionWeightages(Map<String, BigDecimal> value) {
        this.promotionWeightages = value;
    }

    public Integer getMinimumAttendanceDays() { return minimumAttendanceDays; }

    public void setMinimumAttendanceDays(Integer value) { this.minimumAttendanceDays = value; }

    public int getMaximumDisciplinaryActions() { return maximumDisciplinaryActions; }

    public void setMaximumDisciplinaryActions(int value) { this.maximumDisciplinaryActions = value; }

    public boolean isRequireParentMeeting() { return requireParentMeeting; }

    public void setRequireParentMeeting(boolean value) { this.requireParentMeeting = value; }

    public BigDecimal getGraceMarksAllowed() { return graceMarksAllowed; }

    public void setGraceMarksAllowed(BigDecimal value) { this.graceMarksAllowed = value; }

    public boolean isAllowConditionalPromotion() { return allowConditionalPromotion; }

    public void setAllowConditionalPromotion(boolean value) { this.allowConditionalPromotion = value; }

    public boolean isHasRemedialOption() { return hasRemedialOption; }

    public void setHasRemedialOption(boolean value) { this.hasRemedialOption = value; }

    public List<Long> getRemedialSubjects() { return remedialSubjects; }

    public void setRemedialSubjects(List<Long> value) { this.remedialSubjects = value; }

    public boolean isActive() { return active; }

    public void setActive(boolean active) { this.active = active; }
}
