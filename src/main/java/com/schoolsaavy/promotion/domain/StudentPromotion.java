package com.schoolsaavy.promotion.domain;

import com.schoolsaavy.academics.domain.AcademicYear;
import com.schoolsaavy.academics.domain.ClassRoom;
import com.schoolsaavy.common.persistence.SoftDeletableEntity;
import com.schoolsaavy.identity.domain.School;
import com.schoolsaavy.identity.domain.Student;
import com.schoolsaavy.identity.domain.User;
import com.schoolsaavy.promotion.service.PromotionRules;
import io.hypersistence.utils.hibernate.type.json.JsonType;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * {@code student_promotions} — one student's outcome for one academic year.
 *
 * <p>Unique on {@code (student_id, academic_year_id)}: re-evaluating a student
 * updates their row rather than adding a second verdict.
 *
 * <p>The row keeps <b>every input to the decision</b>, not just the verdict — the
 * three percentages, the weighted score, each criterion's pass/fail, and the full
 * {@code criteria_details} JSON. A parent asking why their child was held back
 * deserves an answer, and it has to survive later changes to the criteria.
 */
@Entity
@Table(name = "student_promotions")
public class StudentPromotion extends SoftDeletableEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "school_id", nullable = false)
    private School school;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "student_id", nullable = false)
    private Student student;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "academic_year_id", nullable = false)
    private AcademicYear academicYear;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "from_class_id", nullable = false)
    private ClassRoom fromClass;

    /** Null while pending, or when the student failed and stays put. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "to_class_id")
    private ClassRoom toClass;

    @Convert(converter = PromotionStatus.PromotionStatusConverter.class)
    @Column(name = "promotion_status", nullable = false)
    private PromotionStatus promotionStatus = PromotionStatus.PENDING;

    @Column(name = "attendance_percentage", precision = 5, scale = 2)
    private BigDecimal attendancePercentage;

    @Column(name = "assignment_average", precision = 5, scale = 2)
    private BigDecimal assignmentAverage;

    @Column(name = "assessment_average", precision = 5, scale = 2)
    private BigDecimal assessmentAverage;

    @Column(name = "overall_score", precision = 5, scale = 2)
    private BigDecimal overallScore;

    /**
     * The same value as {@code overall_score} — the source writes the weighted
     * score into both columns. Kept because reports read one or the other (A47).
     */
    @Column(name = "final_percentage", precision = 5, scale = 2)
    private BigDecimal finalPercentage;

    @org.hibernate.annotations.Type(JsonType.class)
    @Column(name = "criteria_details", columnDefinition = "json")
    private Map<String, Object> criteriaDetails;

    @Column(name = "attendance_criteria_met", nullable = false)
    private boolean attendanceCriteriaMet;

    @Column(name = "assignment_criteria_met", nullable = false)
    private boolean assignmentCriteriaMet;

    @Column(name = "assessment_criteria_met", nullable = false)
    private boolean assessmentCriteriaMet;

    @Column(name = "overall_criteria_met", nullable = false)
    private boolean overallCriteriaMet;

    @Column(name = "promotion_reason", columnDefinition = "TEXT")
    private String promotionReason;

    @Column(name = "admin_comments", columnDefinition = "TEXT")
    private String adminComments;

    @Column(name = "is_manual_override", nullable = false)
    private boolean manualOverride;

    @Column(name = "override_reason", columnDefinition = "TEXT")
    private String overrideReason;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "evaluated_by")
    private User evaluatedBy;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "approved_by")
    private User approvedBy;

    @Column(name = "evaluation_date")
    private LocalDateTime evaluationDate;

    @Column(name = "approval_date")
    private LocalDateTime approvalDate;

    @Column(name = "requires_remedial", nullable = false)
    private boolean requiresRemedial;

    @org.hibernate.annotations.Type(JsonType.class)
    @Column(name = "remedial_subjects", columnDefinition = "json")
    private List<Long> remedialSubjects;

    @Column(name = "remedial_deadline")
    private LocalDate remedialDeadline;

    @Convert(converter = RemedialStatus.RemedialStatusConverter.class)
    @Column(name = "remedial_status", nullable = false)
    private RemedialStatus remedialStatus = RemedialStatus.NOT_REQUIRED;

    @Column(name = "parent_notified", nullable = false)
    private boolean parentNotified;

    @Column(name = "parent_notification_date")
    private LocalDateTime parentNotificationDate;

    @Column(name = "parent_meeting_required", nullable = false)
    private boolean parentMeetingRequired;

    @Column(name = "parent_meeting_completed", nullable = false)
    private boolean parentMeetingCompleted;

    @Column(name = "parent_meeting_date")
    private LocalDateTime parentMeetingDate;

    public StudentPromotion() {
    }

    // --- behaviour -----------------------------------------------------------

    /**
     * Records an automatic evaluation.
     *
     * <p>Never touches a row already overridden by hand: an administrator's
     * decision outranks a re-run of the evaluator, and silently reverting one would
     * be worse than refusing to update.
     *
     * @return whether the evaluation was applied
     */
    public boolean applyEvaluation(PromotionRules.Evaluation evaluation,
                                   PromotionRules.Performance performance,
                                   PromotionStatus status,
                                   User evaluator) {
        if (manualOverride) {
            return false;
        }

        this.attendancePercentage = performance.attendancePercentage();
        this.assignmentAverage = performance.assignmentAverage();
        this.assessmentAverage = performance.assessmentAverage();

        // Both columns get the weighted score, as the source writes them.
        this.overallScore = evaluation.weightedScore();
        this.finalPercentage = evaluation.weightedScore();

        this.attendanceCriteriaMet = evaluation.attendanceMet();
        this.assignmentCriteriaMet = evaluation.assignmentMet();
        this.assessmentCriteriaMet = evaluation.assessmentMet();
        this.overallCriteriaMet = evaluation.overallMet();

        this.promotionStatus = status;
        this.promotionReason = evaluation.reason();
        this.evaluatedBy = evaluator;
        this.evaluationDate = LocalDateTime.now();
        return true;
    }

    /**
     * Overrides the evaluated outcome by hand.
     *
     * <p>Sets {@code is_manual_override}, which stops later automatic evaluations
     * from reverting it. The reason is kept alongside the original computed
     * figures — the evidence for the original decision is not erased.
     */
    public void override(PromotionStatus status, ClassRoom target,
                         String reason, User approver) {
        this.promotionStatus = status;
        this.toClass = target;
        this.manualOverride = true;
        this.overrideReason = reason;
        this.approvedBy = approver;
        this.approvalDate = LocalDateTime.now();
    }

    /** Whether this outcome moves the student to another class. */
    public boolean movesClass() {
        return (promotionStatus == PromotionStatus.PROMOTED
                || promotionStatus == PromotionStatus.CONDITIONALLY_PROMOTED)
                && toClass != null;
    }

    // --- accessors -----------------------------------------------------------

    public School getSchool() { return school; }

    public void setSchool(School school) { this.school = school; }

    public Student getStudent() { return student; }

    public void setStudent(Student student) { this.student = student; }

    public AcademicYear getAcademicYear() { return academicYear; }

    public void setAcademicYear(AcademicYear academicYear) { this.academicYear = academicYear; }

    public ClassRoom getFromClass() { return fromClass; }

    public void setFromClass(ClassRoom fromClass) { this.fromClass = fromClass; }

    public ClassRoom getToClass() { return toClass; }

    public void setToClass(ClassRoom toClass) { this.toClass = toClass; }

    public PromotionStatus getPromotionStatus() { return promotionStatus; }

    public void setPromotionStatus(PromotionStatus status) { this.promotionStatus = status; }

    public BigDecimal getAttendancePercentage() { return attendancePercentage; }

    public void setAttendancePercentage(BigDecimal value) { this.attendancePercentage = value; }

    public BigDecimal getAssignmentAverage() { return assignmentAverage; }

    public void setAssignmentAverage(BigDecimal value) { this.assignmentAverage = value; }

    public BigDecimal getAssessmentAverage() { return assessmentAverage; }

    public void setAssessmentAverage(BigDecimal value) { this.assessmentAverage = value; }

    public BigDecimal getOverallScore() { return overallScore; }

    public void setOverallScore(BigDecimal value) { this.overallScore = value; }

    public BigDecimal getFinalPercentage() { return finalPercentage; }

    public void setFinalPercentage(BigDecimal value) { this.finalPercentage = value; }

    public Map<String, Object> getCriteriaDetails() { return criteriaDetails; }

    public void setCriteriaDetails(Map<String, Object> value) { this.criteriaDetails = value; }

    public boolean isAttendanceCriteriaMet() { return attendanceCriteriaMet; }

    public void setAttendanceCriteriaMet(boolean value) { this.attendanceCriteriaMet = value; }

    public boolean isAssignmentCriteriaMet() { return assignmentCriteriaMet; }

    public void setAssignmentCriteriaMet(boolean value) { this.assignmentCriteriaMet = value; }

    public boolean isAssessmentCriteriaMet() { return assessmentCriteriaMet; }

    public void setAssessmentCriteriaMet(boolean value) { this.assessmentCriteriaMet = value; }

    public boolean isOverallCriteriaMet() { return overallCriteriaMet; }

    public void setOverallCriteriaMet(boolean value) { this.overallCriteriaMet = value; }

    public String getPromotionReason() { return promotionReason; }

    public void setPromotionReason(String value) { this.promotionReason = value; }

    public String getAdminComments() { return adminComments; }

    public void setAdminComments(String value) { this.adminComments = value; }

    public boolean isManualOverride() { return manualOverride; }

    public void setManualOverride(boolean value) { this.manualOverride = value; }

    public String getOverrideReason() { return overrideReason; }

    public void setOverrideReason(String value) { this.overrideReason = value; }

    public User getEvaluatedBy() { return evaluatedBy; }

    public void setEvaluatedBy(User value) { this.evaluatedBy = value; }

    public User getApprovedBy() { return approvedBy; }

    public void setApprovedBy(User value) { this.approvedBy = value; }

    public LocalDateTime getEvaluationDate() { return evaluationDate; }

    public void setEvaluationDate(LocalDateTime value) { this.evaluationDate = value; }

    public LocalDateTime getApprovalDate() { return approvalDate; }

    public void setApprovalDate(LocalDateTime value) { this.approvalDate = value; }

    public boolean isRequiresRemedial() { return requiresRemedial; }

    public void setRequiresRemedial(boolean value) { this.requiresRemedial = value; }

    public List<Long> getRemedialSubjects() { return remedialSubjects; }

    public void setRemedialSubjects(List<Long> value) { this.remedialSubjects = value; }

    public LocalDate getRemedialDeadline() { return remedialDeadline; }

    public void setRemedialDeadline(LocalDate value) { this.remedialDeadline = value; }

    public RemedialStatus getRemedialStatus() { return remedialStatus; }

    public void setRemedialStatus(RemedialStatus value) { this.remedialStatus = value; }

    public boolean isParentNotified() { return parentNotified; }

    public void setParentNotified(boolean value) { this.parentNotified = value; }

    public LocalDateTime getParentNotificationDate() { return parentNotificationDate; }

    public void setParentNotificationDate(LocalDateTime value) { this.parentNotificationDate = value; }

    public boolean isParentMeetingRequired() { return parentMeetingRequired; }

    public void setParentMeetingRequired(boolean value) { this.parentMeetingRequired = value; }

    public boolean isParentMeetingCompleted() { return parentMeetingCompleted; }

    public void setParentMeetingCompleted(boolean value) { this.parentMeetingCompleted = value; }

    public LocalDateTime getParentMeetingDate() { return parentMeetingDate; }

    public void setParentMeetingDate(LocalDateTime value) { this.parentMeetingDate = value; }
}
