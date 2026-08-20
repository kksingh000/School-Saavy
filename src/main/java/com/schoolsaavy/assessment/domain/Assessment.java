package com.schoolsaavy.assessment.domain;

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
 * {@code assessments} — a scheduled exam or test for one class and subject.
 *
 * <h2>Two academic-year columns</h2>
 * This table carries <strong>both</strong> {@code academic_year_id} (a FK, added
 * later by {@code 2025_08_17_000002}) and {@code academic_year} (free-text
 * {@code VARCHAR}, e.g. {@code "2024-25"}, present from the start). They are not
 * kept in sync by anything, and the index
 * {@code (academic_year, term)} is on the text column while the FK has its own.
 * Both are mapped; the FK is authoritative for new records.
 *
 * <p>No soft deletes on this table.
 */
@Entity
@Table(name = "assessments")
public class Assessment extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "school_id", nullable = false)
    private School school;

    /** Nullable FK, added by a later migration. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "academic_year_id")
    private AcademicYear academicYearRef;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "assessment_type_id", nullable = false)
    private AssessmentType assessmentType;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "class_id", nullable = false)
    private ClassRoom classRoom;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "subject_id", nullable = false)
    private Subject subject;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "teacher_id", nullable = false)
    private Teacher teacher;

    @Column(name = "title", nullable = false)
    private String title;

    @Column(name = "code")
    private String code;

    @Column(name = "description", columnDefinition = "text")
    private String description;

    @Column(name = "assessment_date", nullable = false)
    private LocalDate assessmentDate;

    @Column(name = "start_time", nullable = false)
    private LocalTime startTime;

    @Column(name = "end_time", nullable = false)
    private LocalTime endTime;

    @Column(name = "duration_minutes", nullable = false)
    private int durationMinutes;

    @Column(name = "total_marks", nullable = false)
    private int totalMarks;

    @Column(name = "passing_marks", nullable = false)
    private int passingMarks;

    @Type(JsonType.class)
    @Column(name = "marking_scheme", columnDefinition = "json")
    private JsonNode markingScheme;

    @Column(name = "syllabus_covered", columnDefinition = "text")
    private String syllabusCovered;

    @Type(JsonType.class)
    @Column(name = "topics", columnDefinition = "json")
    private JsonNode topics;

    @Type(JsonType.class)
    @Column(name = "instructions", columnDefinition = "json")
    private JsonNode instructions;

    @Convert(converter = AssessmentStatus.AssessmentStatusConverter.class)
    @Column(name = "status", nullable = false)
    private AssessmentStatus status = AssessmentStatus.SCHEDULED;

    /** Free-text year label, independent of {@link #academicYearRef}. */
    @Column(name = "academic_year", nullable = false)
    private String academicYearLabel;

    @Column(name = "term")
    private String term;

    @Column(name = "is_active", nullable = false)
    private boolean active = true;

    @Type(JsonType.class)
    @Column(name = "custom_fields", columnDefinition = "json")
    private JsonNode customFields;

    public Assessment() {
        // JPA
    }

    public LocalDateTime startsAt() {
        return assessmentDate.atTime(startTime);
    }

    public LocalDateTime endsAt() {
        return assessmentDate.atTime(endTime);
    }

    /**
     * The status this assessment should hold at {@code now}, based purely on the
     * clock — the rule the five-minute scheduler applies.
     *
     * <p>Returns the current status unchanged when it is not auto-advanceable, so
     * cancelled and results-published assessments are never rewound.
     */
    public AssessmentStatus statusAt(LocalDateTime now) {
        if (status == null || !status.isAutoAdvanceable()) {
            return status;
        }
        if (now.isBefore(startsAt())) {
            return AssessmentStatus.SCHEDULED;
        }
        if (now.isBefore(endsAt())) {
            return AssessmentStatus.IN_PROGRESS;
        }
        return AssessmentStatus.COMPLETED;
    }

    /** Whether a mark is a pass, by the assessment's own threshold. */
    public boolean isPass(java.math.BigDecimal marksObtained) {
        return marksObtained != null
                && marksObtained.compareTo(java.math.BigDecimal.valueOf(passingMarks)) >= 0;
    }

    public School getSchool() { return school; }
    public void setSchool(School school) { this.school = school; }

    public AcademicYear getAcademicYearRef() { return academicYearRef; }
    public void setAcademicYearRef(AcademicYear academicYearRef) { this.academicYearRef = academicYearRef; }

    public AssessmentType getAssessmentType() { return assessmentType; }
    public void setAssessmentType(AssessmentType assessmentType) { this.assessmentType = assessmentType; }

    public ClassRoom getClassRoom() { return classRoom; }
    public void setClassRoom(ClassRoom classRoom) { this.classRoom = classRoom; }

    public Subject getSubject() { return subject; }
    public void setSubject(Subject subject) { this.subject = subject; }

    public Teacher getTeacher() { return teacher; }
    public void setTeacher(Teacher teacher) { this.teacher = teacher; }

    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }

    public String getCode() { return code; }
    public void setCode(String code) { this.code = code; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    public LocalDate getAssessmentDate() { return assessmentDate; }
    public void setAssessmentDate(LocalDate assessmentDate) { this.assessmentDate = assessmentDate; }

    public LocalTime getStartTime() { return startTime; }
    public void setStartTime(LocalTime startTime) { this.startTime = startTime; }

    public LocalTime getEndTime() { return endTime; }
    public void setEndTime(LocalTime endTime) { this.endTime = endTime; }

    public int getDurationMinutes() { return durationMinutes; }
    public void setDurationMinutes(int durationMinutes) { this.durationMinutes = durationMinutes; }

    public int getTotalMarks() { return totalMarks; }
    public void setTotalMarks(int totalMarks) { this.totalMarks = totalMarks; }

    public int getPassingMarks() { return passingMarks; }
    public void setPassingMarks(int passingMarks) { this.passingMarks = passingMarks; }

    public JsonNode getMarkingScheme() { return markingScheme; }
    public void setMarkingScheme(JsonNode markingScheme) { this.markingScheme = markingScheme; }

    public String getSyllabusCovered() { return syllabusCovered; }
    public void setSyllabusCovered(String syllabusCovered) { this.syllabusCovered = syllabusCovered; }

    public JsonNode getTopics() { return topics; }
    public void setTopics(JsonNode topics) { this.topics = topics; }

    public JsonNode getInstructions() { return instructions; }
    public void setInstructions(JsonNode instructions) { this.instructions = instructions; }

    public AssessmentStatus getStatus() { return status; }
    public void setStatus(AssessmentStatus status) { this.status = status; }

    public String getAcademicYearLabel() { return academicYearLabel; }
    public void setAcademicYearLabel(String academicYearLabel) { this.academicYearLabel = academicYearLabel; }

    public String getTerm() { return term; }
    public void setTerm(String term) { this.term = term; }

    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }

    public JsonNode getCustomFields() { return customFields; }
    public void setCustomFields(JsonNode customFields) { this.customFields = customFields; }
}
