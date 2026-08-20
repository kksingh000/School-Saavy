package com.schoolsaavy.assignment.domain;

import com.fasterxml.jackson.databind.JsonNode;
import com.schoolsaavy.academics.domain.AcademicYear;
import com.schoolsaavy.academics.domain.ClassRoom;
import com.schoolsaavy.academics.domain.Subject;
import com.schoolsaavy.common.persistence.BaseEntity;
import com.schoolsaavy.identity.domain.School;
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

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

/**
 * {@code assignments} — work set for a class in one subject.
 *
 * <p>No soft deletes on this table: deleting an assignment removes it outright and
 * cascades to its submissions.
 *
 * <h2>Due date is a date plus an optional time</h2>
 * {@code due_date} is a {@code DATE} and {@code due_time} a nullable {@code TIME}.
 * When no time is set, "late" is judged against the end of the due date — see
 * {@link #dueAt()}.
 */
@Entity
@Table(name = "assignments")
public class Assignment extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "school_id", nullable = false)
    private School school;

    /** Nullable: added by {@code 2025_08_17_000001}. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "academic_year_id")
    private AcademicYear academicYear;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "teacher_id", nullable = false)
    private Teacher teacher;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "class_id", nullable = false)
    private ClassRoom classRoom;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "subject_id", nullable = false)
    private Subject subject;

    @Column(name = "title", nullable = false)
    private String title;

    @Column(name = "description", columnDefinition = "text")
    private String description;

    @Column(name = "instructions", columnDefinition = "text")
    private String instructions;

    @Convert(converter = AssignmentType.AssignmentTypeConverter.class)
    @Column(name = "type", nullable = false)
    private AssignmentType type = AssignmentType.HOMEWORK;

    @Convert(converter = AssignmentStatus.AssignmentStatusConverter.class)
    @Column(name = "status", nullable = false)
    private AssignmentStatus status = AssignmentStatus.DRAFT;

    @Column(name = "assigned_date", nullable = false)
    private LocalDate assignedDate;

    @Column(name = "due_date", nullable = false)
    private LocalDate dueDate;

    @Column(name = "due_time")
    private LocalTime dueTime;

    /**
     * {@code INT NOT NULL DEFAULT 100} — <strong>never null</strong>, which is what
     * collapses the source's feedback-only grading branch (A25 / D-031).
     */
    @Column(name = "max_marks", nullable = false)
    private int maxMarks = 100;

    @Type(JsonType.class)
    @Column(name = "attachments", columnDefinition = "json")
    private JsonNode attachments;

    @Column(name = "allow_late_submission", nullable = false)
    private boolean allowLateSubmission = false;

    @Column(name = "grading_criteria", columnDefinition = "text")
    private String gradingCriteria;

    @Column(name = "is_active", nullable = false)
    private boolean active = true;

    public Assignment() {
        // JPA
    }

    /**
     * The moment work becomes late.
     *
     * <p>With no {@code due_time}, the deadline is the end of the due date — so an
     * assignment due "today" is not late until midnight.
     */
    public LocalDateTime dueAt() {
        return dueTime != null ? dueDate.atTime(dueTime) : dueDate.atTime(LocalTime.MAX);
    }

    /** Whether a submission made at {@code when} counts as late. */
    public boolean isLate(LocalDateTime when) {
        return when.isAfter(dueAt());
    }

    /** Whether the deadline has passed as of {@code when}. */
    public boolean isOverdue(LocalDateTime when) {
        return when.isAfter(dueAt());
    }

    /**
     * Whether a student may still submit.
     *
     * <p>Drafts are not submittable at all; past the deadline it depends on
     * {@link #allowLateSubmission}.
     */
    public boolean acceptsSubmissionAt(LocalDateTime when) {
        if (!status.isVisibleToStudents() || !active) {
            return false;
        }
        return !isOverdue(when) || allowLateSubmission;
    }

    public School getSchool() { return school; }
    public void setSchool(School school) { this.school = school; }

    public AcademicYear getAcademicYear() { return academicYear; }
    public void setAcademicYear(AcademicYear academicYear) { this.academicYear = academicYear; }

    public Teacher getTeacher() { return teacher; }
    public void setTeacher(Teacher teacher) { this.teacher = teacher; }

    public ClassRoom getClassRoom() { return classRoom; }
    public void setClassRoom(ClassRoom classRoom) { this.classRoom = classRoom; }

    public Subject getSubject() { return subject; }
    public void setSubject(Subject subject) { this.subject = subject; }

    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    public String getInstructions() { return instructions; }
    public void setInstructions(String instructions) { this.instructions = instructions; }

    public AssignmentType getType() { return type; }
    public void setType(AssignmentType type) { this.type = type; }

    public AssignmentStatus getStatus() { return status; }
    public void setStatus(AssignmentStatus status) { this.status = status; }

    public LocalDate getAssignedDate() { return assignedDate; }
    public void setAssignedDate(LocalDate assignedDate) { this.assignedDate = assignedDate; }

    public LocalDate getDueDate() { return dueDate; }
    public void setDueDate(LocalDate dueDate) { this.dueDate = dueDate; }

    public LocalTime getDueTime() { return dueTime; }
    public void setDueTime(LocalTime dueTime) { this.dueTime = dueTime; }

    public int getMaxMarks() { return maxMarks; }
    public void setMaxMarks(int maxMarks) { this.maxMarks = maxMarks; }

    public JsonNode getAttachments() { return attachments; }
    public void setAttachments(JsonNode attachments) { this.attachments = attachments; }

    public boolean isAllowLateSubmission() { return allowLateSubmission; }
    public void setAllowLateSubmission(boolean allowLateSubmission) {
        this.allowLateSubmission = allowLateSubmission;
    }

    public String getGradingCriteria() { return gradingCriteria; }
    public void setGradingCriteria(String gradingCriteria) { this.gradingCriteria = gradingCriteria; }

    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }
}
