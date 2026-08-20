package com.schoolsaavy.fees.domain;

import com.schoolsaavy.common.persistence.SoftDeletableEntity;
import com.schoolsaavy.identity.domain.School;
import com.schoolsaavy.identity.domain.Student;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import org.hibernate.annotations.SQLDelete;
import org.hibernate.annotations.SQLRestriction;

import java.time.LocalDate;

/**
 * {@code student_fee_plans} — one student's enrolment onto a fee structure.
 *
 * <p>This is what turns a structure into money owed: creating a plan generates
 * {@link FeeInstallment} rows from the structure's components, dated from
 * {@link #startDate}.
 *
 * <p>Unique on {@code (school_id, student_id, fee_structure_id)} — added by
 * {@code 2025_09_07_233546}, which also de-duplicated existing rows. A student
 * cannot be enrolled on the same structure twice.
 */
@Entity
@Table(name = "student_fee_plans")
@SQLDelete(sql = "UPDATE student_fee_plans SET deleted_at = CURRENT_TIMESTAMP WHERE id = ?")
@SQLRestriction("deleted_at IS NULL")
public class StudentFeePlan extends SoftDeletableEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "school_id", nullable = false)
    private School school;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "student_id", nullable = false)
    private Student student;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "fee_structure_id", nullable = false)
    private FeeStructure feeStructure;

    /** The first installment falls on this date; the rest step from it. */
    @Column(name = "start_date", nullable = false)
    private LocalDate startDate;

    @Column(name = "end_date")
    private LocalDate endDate;

    @Column(name = "is_active", nullable = false)
    private boolean active = true;

    public StudentFeePlan() {
        // JPA
    }

    public School getSchool() { return school; }
    public void setSchool(School school) { this.school = school; }

    public Student getStudent() { return student; }
    public void setStudent(Student student) { this.student = student; }

    public FeeStructure getFeeStructure() { return feeStructure; }
    public void setFeeStructure(FeeStructure feeStructure) { this.feeStructure = feeStructure; }

    public LocalDate getStartDate() { return startDate; }
    public void setStartDate(LocalDate startDate) { this.startDate = startDate; }

    public LocalDate getEndDate() { return endDate; }
    public void setEndDate(LocalDate endDate) { this.endDate = endDate; }

    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }
}
