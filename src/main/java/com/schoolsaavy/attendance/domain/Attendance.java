package com.schoolsaavy.attendance.domain;

import com.schoolsaavy.academics.domain.AcademicYear;
import com.schoolsaavy.academics.domain.ClassRoom;
import com.schoolsaavy.common.persistence.BaseEntity;
import com.schoolsaavy.identity.domain.School;
import com.schoolsaavy.identity.domain.Student;
import com.schoolsaavy.identity.domain.User;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.time.LocalDate;
import java.time.LocalTime;

/**
 * {@code attendances} — one student's status for one day.
 *
 * <h2>One record per student per day, not per class</h2>
 * The unique constraint is {@code (student_id, date)} — it does <strong>not</strong>
 * include {@code class_id}. So a student has at most one attendance row per day
 * across the whole school: marking them in a second class on the same date
 * <em>overwrites</em> the first record rather than adding one.
 *
 * <p>That makes this a daily register, not a per-period one, which is consistent
 * with how the source's bulk endpoint is used (one call per class per day). It does
 * mean a student enrolled in two classes cannot be marked separately for each.
 * Preserved; flagged as A24.
 *
 * <h2>{@code marked_by} is a user, not a teacher</h2>
 * The column references {@code users.id}. The source model carries an explicit
 * warning comment about this, because the adjacent {@code teacher_id} columns
 * elsewhere invite the opposite assumption.
 *
 * <p>No soft deletes on this table.
 */
@Entity
@Table(name = "attendances")
public class Attendance extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "school_id", nullable = false)
    private School school;

    /** Nullable: added by {@code 2025_08_17_000006}, so older rows have none. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "academic_year_id")
    private AcademicYear academicYear;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "class_id", nullable = false)
    private ClassRoom classRoom;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "student_id", nullable = false)
    private Student student;

    @Column(name = "date", nullable = false)
    private LocalDate date;

    @Convert(converter = AttendanceStatus.AttendanceStatusConverter.class)
    @Column(name = "status", nullable = false)
    private AttendanceStatus status;

    @Column(name = "check_in_time")
    private LocalTime checkInTime;

    @Column(name = "check_out_time")
    private LocalTime checkOutTime;

    @Column(name = "remarks", columnDefinition = "text")
    private String remarks;

    /** The USER who marked it — see the class javadoc. */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "marked_by", nullable = false)
    private User markedBy;

    public Attendance() {
        // JPA
    }

    public School getSchool() { return school; }
    public void setSchool(School school) { this.school = school; }

    public AcademicYear getAcademicYear() { return academicYear; }
    public void setAcademicYear(AcademicYear academicYear) { this.academicYear = academicYear; }

    public ClassRoom getClassRoom() { return classRoom; }
    public void setClassRoom(ClassRoom classRoom) { this.classRoom = classRoom; }

    public Student getStudent() { return student; }
    public void setStudent(Student student) { this.student = student; }

    public LocalDate getDate() { return date; }
    public void setDate(LocalDate date) { this.date = date; }

    public AttendanceStatus getStatus() { return status; }
    public void setStatus(AttendanceStatus status) { this.status = status; }

    public LocalTime getCheckInTime() { return checkInTime; }
    public void setCheckInTime(LocalTime checkInTime) { this.checkInTime = checkInTime; }

    public LocalTime getCheckOutTime() { return checkOutTime; }
    public void setCheckOutTime(LocalTime checkOutTime) { this.checkOutTime = checkOutTime; }

    public String getRemarks() { return remarks; }
    public void setRemarks(String remarks) { this.remarks = remarks; }

    public User getMarkedBy() { return markedBy; }
    public void setMarkedBy(User markedBy) { this.markedBy = markedBy; }
}
