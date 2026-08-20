package com.schoolsaavy.academics.domain;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import com.schoolsaavy.common.persistence.BaseEntity;
import com.schoolsaavy.identity.domain.Student;
import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Converter;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.Optional;

/**
 * {@code class_student} — a student's enrolment in a class for an academic year.
 *
 * <p>An entity rather than a plain join table: it carries {@code roll_number},
 * enrolment dates, an {@code enrollment_type} and free-text notes, all of which
 * Eloquent surfaces as pivot attributes.
 *
 * <p><strong>This is where a student's roll number lives.</strong> Migration
 * {@code 2025_08_20_175619} dropped {@code students.roll_number}, because the
 * number is per-enrolment — it changes when the student changes class.
 *
 * <p>Two unique constraints: {@code (class_id, roll_number)} and
 * {@code (class_id, student_id)}. Note neither includes {@code academic_year_id},
 * so a student cannot be re-enrolled in the <em>same</em> class for a later year —
 * which constrains how repeating a year can be recorded.
 */
@Entity
@Table(name = "class_student")
public class ClassStudent extends BaseEntity {

    /** {@code ENUM('promoted','transferred','new_admission','repeated')}. */
    public enum EnrollmentType {
        PROMOTED("promoted"),
        TRANSFERRED("transferred"),
        NEW_ADMISSION("new_admission"),
        REPEATED("repeated");

        private final String value;

        EnrollmentType(String value) {
            this.value = value;
        }

        @JsonValue
        public String getValue() {
            return value;
        }

        @JsonCreator
        public static EnrollmentType fromValue(String value) {
            return parse(value).orElseThrow(() ->
                    new IllegalArgumentException("Unknown enrollment type: " + value));
        }

        public static Optional<EnrollmentType> parse(String value) {
            if (value == null) {
                return Optional.empty();
            }
            return Arrays.stream(values())
                    .filter(t -> t.value.equalsIgnoreCase(value))
                    .findFirst();
        }
    }

    @Converter
    public static class EnrollmentTypeConverter implements AttributeConverter<EnrollmentType, String> {
        @Override
        public String convertToDatabaseColumn(EnrollmentType attribute) {
            return attribute == null ? null : attribute.getValue();
        }

        @Override
        public EnrollmentType convertToEntityAttribute(String dbData) {
            return EnrollmentType.parse(dbData).orElse(null);
        }
    }

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "class_id", nullable = false)
    private ClassRoom classRoom;

    /** Nullable: rows predate the column, added by {@code 2025_08_17_000005}. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "academic_year_id")
    private AcademicYear academicYear;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "student_id", nullable = false)
    private Student student;

    /** Unique within the class. Integer, not a string. */
    @Column(name = "roll_number", nullable = false)
    private int rollNumber;

    @Column(name = "enrolled_date", nullable = false)
    private LocalDate enrolledDate;

    @Column(name = "left_date")
    private LocalDate leftDate;

    @Column(name = "is_active", nullable = false)
    private boolean active = true;

    @Convert(converter = EnrollmentTypeConverter.class)
    @Column(name = "enrollment_type", nullable = false)
    private EnrollmentType enrollmentType = EnrollmentType.NEW_ADMISSION;

    @Column(name = "enrollment_notes", columnDefinition = "text")
    private String enrollmentNotes;

    public ClassStudent() {
        // JPA
    }

    public ClassRoom getClassRoom() { return classRoom; }
    public void setClassRoom(ClassRoom classRoom) { this.classRoom = classRoom; }

    public AcademicYear getAcademicYear() { return academicYear; }
    public void setAcademicYear(AcademicYear academicYear) { this.academicYear = academicYear; }

    public Student getStudent() { return student; }
    public void setStudent(Student student) { this.student = student; }

    public int getRollNumber() { return rollNumber; }
    public void setRollNumber(int rollNumber) { this.rollNumber = rollNumber; }

    public LocalDate getEnrolledDate() { return enrolledDate; }
    public void setEnrolledDate(LocalDate enrolledDate) { this.enrolledDate = enrolledDate; }

    public LocalDate getLeftDate() { return leftDate; }
    public void setLeftDate(LocalDate leftDate) { this.leftDate = leftDate; }

    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }

    public EnrollmentType getEnrollmentType() { return enrollmentType; }
    public void setEnrollmentType(EnrollmentType enrollmentType) { this.enrollmentType = enrollmentType; }

    public String getEnrollmentNotes() { return enrollmentNotes; }
    public void setEnrollmentNotes(String enrollmentNotes) { this.enrollmentNotes = enrollmentNotes; }
}
