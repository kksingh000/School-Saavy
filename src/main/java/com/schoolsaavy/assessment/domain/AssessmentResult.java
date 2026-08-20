package com.schoolsaavy.assessment.domain;

import com.fasterxml.jackson.databind.JsonNode;
import com.schoolsaavy.common.persistence.BaseEntity;
import com.schoolsaavy.identity.domain.Student;
import com.schoolsaavy.identity.domain.User;
import io.hypersistence.utils.hibernate.type.json.JsonType;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import org.hibernate.annotations.Type;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;

/**
 * {@code assessment_results} — one student's mark for one assessment.
 *
 * <p>Unique on {@code (assessment_id, student_id)}.
 *
 * <h2>Publishing is per-result, not per-assessment</h2>
 * {@code result_published_at} lives on the <em>result</em>, and the assessment
 * separately carries a {@code results_published} status. Publishing an assessment
 * stamps every result; a single result can also be published on its own. The two
 * can therefore disagree — an assessment can read {@code completed} while some of
 * its results are already visible.
 *
 * <p>{@code entered_by} and {@code published_by} reference {@code users.id}, not
 * {@code teachers.id} — the opposite convention to
 * {@code assignment_submissions.graded_by}.
 */
@Entity
@Table(name = "assessment_results")
public class AssessmentResult extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "assessment_id", nullable = false)
    private Assessment assessment;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "student_id", nullable = false)
    private Student student;

    @Column(name = "marks_obtained", nullable = false, precision = 8, scale = 2)
    private BigDecimal marksObtained;

    @Column(name = "percentage", nullable = false, precision = 5, scale = 2)
    private BigDecimal percentage;

    @Column(name = "grade")
    private String grade;

    @Convert(converter = ResultStatus.ResultStatusConverter.class)
    @Column(name = "result_status", nullable = false)
    private ResultStatus resultStatus = ResultStatus.PASS;

    @Column(name = "remarks", columnDefinition = "text")
    private String remarks;

    @Type(JsonType.class)
    @Column(name = "section_wise_marks", columnDefinition = "json")
    private JsonNode sectionWiseMarks;

    @Column(name = "is_absent", nullable = false)
    private boolean absent = false;

    @Column(name = "absence_reason", columnDefinition = "text")
    private String absenceReason;

    @Column(name = "result_published_at")
    private Instant resultPublishedAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "published_by")
    private User publishedBy;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "entered_by", nullable = false)
    private User enteredBy;

    public AssessmentResult() {
        // JPA
    }

    public boolean isPublished() {
        return resultPublishedAt != null;
    }

    /** Stamps this result as visible to students and parents. */
    public void publish(User by, Instant at) {
        this.resultPublishedAt = at;
        this.publishedBy = by;
    }

    /**
     * Recomputes {@link #percentage} and {@link #resultStatus} from the mark.
     *
     * <p>Called whenever the mark changes so the two cannot drift apart — the
     * source recalculates them at each write site, which is easy to miss.
     */
    public void recalculate() {
        this.percentage = percentageOf(marksObtained, assessment == null ? 0 : assessment.getTotalMarks());

        if (absent) {
            this.resultStatus = ResultStatus.ABSENT;
        } else if (resultStatus != ResultStatus.EXEMPTED) {
            // Exempted is a deliberate administrative decision and is never
            // overwritten by the pass/fail threshold.
            this.resultStatus = assessment != null && assessment.isPass(marksObtained)
                    ? ResultStatus.PASS
                    : ResultStatus.FAIL;
        }
    }

    /**
     * Marks as a percentage of the total, to two places.
     *
     * <p>A total of zero yields 0.00 rather than a divide-by-zero — the schema does
     * not stop an assessment being created with {@code total_marks = 0}.
     */
    public static BigDecimal percentageOf(BigDecimal marks, int totalMarks) {
        if (marks == null || totalMarks <= 0) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        return marks.multiply(BigDecimal.valueOf(100))
                .divide(BigDecimal.valueOf(totalMarks), 2, RoundingMode.HALF_UP);
    }

    public Assessment getAssessment() { return assessment; }
    public void setAssessment(Assessment assessment) { this.assessment = assessment; }

    public Student getStudent() { return student; }
    public void setStudent(Student student) { this.student = student; }

    public BigDecimal getMarksObtained() { return marksObtained; }
    public void setMarksObtained(BigDecimal marksObtained) { this.marksObtained = marksObtained; }

    public BigDecimal getPercentage() { return percentage; }
    public void setPercentage(BigDecimal percentage) { this.percentage = percentage; }

    public String getGrade() { return grade; }
    public void setGrade(String grade) { this.grade = grade; }

    public ResultStatus getResultStatus() { return resultStatus; }
    public void setResultStatus(ResultStatus resultStatus) { this.resultStatus = resultStatus; }

    public String getRemarks() { return remarks; }
    public void setRemarks(String remarks) { this.remarks = remarks; }

    public JsonNode getSectionWiseMarks() { return sectionWiseMarks; }
    public void setSectionWiseMarks(JsonNode sectionWiseMarks) { this.sectionWiseMarks = sectionWiseMarks; }

    public boolean isAbsent() { return absent; }
    public void setAbsent(boolean absent) { this.absent = absent; }

    public String getAbsenceReason() { return absenceReason; }
    public void setAbsenceReason(String absenceReason) { this.absenceReason = absenceReason; }

    public Instant getResultPublishedAt() { return resultPublishedAt; }
    public void setResultPublishedAt(Instant resultPublishedAt) { this.resultPublishedAt = resultPublishedAt; }

    public User getPublishedBy() { return publishedBy; }
    public void setPublishedBy(User publishedBy) { this.publishedBy = publishedBy; }

    public User getEnteredBy() { return enteredBy; }
    public void setEnteredBy(User enteredBy) { this.enteredBy = enteredBy; }
}
