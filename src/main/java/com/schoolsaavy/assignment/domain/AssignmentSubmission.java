package com.schoolsaavy.assignment.domain;

import com.fasterxml.jackson.databind.JsonNode;
import com.schoolsaavy.common.persistence.BaseEntity;
import com.schoolsaavy.identity.domain.Student;
import com.schoolsaavy.identity.domain.Teacher;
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
import java.time.LocalDateTime;

/**
 * {@code assignment_submissions} — one student's response to an assignment.
 *
 * <p>Unique on {@code (assignment_id, student_id)}: a student has at most one
 * submission row per assignment, which is re-used across resubmissions rather
 * than versioned. Sending work back for revision therefore <em>overwrites</em> the
 * previous attempt; earlier content is not retained.
 *
 * <p>{@code graded_by} references {@code teachers.id} — unlike
 * {@code attendances.marked_by}, which references {@code users.id}. The two
 * conventions sit side by side in this schema.
 */
@Entity
@Table(name = "assignment_submissions")
public class AssignmentSubmission extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "assignment_id", nullable = false)
    private Assignment assignment;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "student_id", nullable = false)
    private Student student;

    @Column(name = "content", columnDefinition = "text")
    private String content;

    @Type(JsonType.class)
    @Column(name = "attachments", columnDefinition = "json")
    private JsonNode attachments;

    @Convert(converter = SubmissionStatus.SubmissionStatusConverter.class)
    @Column(name = "status", nullable = false)
    private SubmissionStatus status = SubmissionStatus.PENDING;

    @Column(name = "submitted_at")
    private LocalDateTime submittedAt;

    /** {@code DECIMAL(5,2)} — nullable, so feedback-only grading is representable. */
    @Column(name = "marks_obtained", precision = 5, scale = 2)
    private BigDecimal marksObtained;

    @Column(name = "teacher_feedback", columnDefinition = "text")
    private String teacherFeedback;

    @Type(JsonType.class)
    @Column(name = "grading_details", columnDefinition = "json")
    private JsonNode gradingDetails;

    @Column(name = "graded_at")
    private LocalDateTime gradedAt;

    /** References {@code teachers.id}, not {@code users.id}. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "graded_by")
    private Teacher gradedBy;

    @Column(name = "is_late_submission", nullable = false)
    private boolean lateSubmission = false;

    public AssignmentSubmission() {
        // JPA
    }

    /** {@code canBeGraded()} — submitted or returned for revision. */
    public boolean canBeGraded() {
        return status != null && status.isGradable();
    }

    /**
     * Applies a grade. {@code marks} may be null for feedback-only grading, which
     * is what D-031 unblocks.
     */
    public void applyGrade(BigDecimal marks, String feedback, JsonNode details,
                           Teacher grader, LocalDateTime at) {
        this.marksObtained = marks;
        this.teacherFeedback = feedback;
        this.gradingDetails = details;
        this.gradedBy = grader;
        this.gradedAt = at;
        this.status = SubmissionStatus.GRADED;
    }

    /**
     * Sends the work back for revision.
     *
     * <p>Clears the mark and the grading timestamp — the submission is no longer
     * graded — but <em>keeps</em> the feedback, since that is what tells the
     * student what to change.
     */
    public void returnForRevision(String feedback, LocalDateTime at) {
        this.teacherFeedback = feedback;
        this.marksObtained = null;
        this.gradedAt = null;
        this.gradingDetails = null;
        this.status = SubmissionStatus.RETURNED;
    }

    /** Records a submission, stamping lateness against the assignment's deadline. */
    public void submit(String content, JsonNode attachments, LocalDateTime at) {
        this.content = content;
        this.attachments = attachments;
        this.submittedAt = at;
        this.lateSubmission = assignment != null && assignment.isLate(at);
        this.status = SubmissionStatus.SUBMITTED;
    }

    public Assignment getAssignment() { return assignment; }
    public void setAssignment(Assignment assignment) { this.assignment = assignment; }

    public Student getStudent() { return student; }
    public void setStudent(Student student) { this.student = student; }

    public String getContent() { return content; }
    public void setContent(String content) { this.content = content; }

    public JsonNode getAttachments() { return attachments; }
    public void setAttachments(JsonNode attachments) { this.attachments = attachments; }

    public SubmissionStatus getStatus() { return status; }
    public void setStatus(SubmissionStatus status) { this.status = status; }

    public LocalDateTime getSubmittedAt() { return submittedAt; }
    public void setSubmittedAt(LocalDateTime submittedAt) { this.submittedAt = submittedAt; }

    public BigDecimal getMarksObtained() { return marksObtained; }
    public void setMarksObtained(BigDecimal marksObtained) { this.marksObtained = marksObtained; }

    public String getTeacherFeedback() { return teacherFeedback; }
    public void setTeacherFeedback(String teacherFeedback) { this.teacherFeedback = teacherFeedback; }

    public JsonNode getGradingDetails() { return gradingDetails; }
    public void setGradingDetails(JsonNode gradingDetails) { this.gradingDetails = gradingDetails; }

    public LocalDateTime getGradedAt() { return gradedAt; }
    public void setGradedAt(LocalDateTime gradedAt) { this.gradedAt = gradedAt; }

    public Teacher getGradedBy() { return gradedBy; }
    public void setGradedBy(Teacher gradedBy) { this.gradedBy = gradedBy; }

    public boolean isLateSubmission() { return lateSubmission; }
    public void setLateSubmission(boolean lateSubmission) { this.lateSubmission = lateSubmission; }
}
