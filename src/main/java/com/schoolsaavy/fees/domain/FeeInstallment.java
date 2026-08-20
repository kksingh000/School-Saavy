package com.schoolsaavy.fees.domain;

import com.schoolsaavy.common.persistence.BaseEntity;
import com.schoolsaavy.identity.domain.School;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;

/**
 * {@code fee_installments} — one dated amount a student owes.
 *
 * <p>Generated from a {@link StudentFeePlanComponent}: a monthly component yields
 * twelve of these. This is the row payments are allocated against.
 *
 * <p>No soft deletes — regenerating a plan's schedule deletes and recreates.
 */
@Entity
@Table(name = "fee_installments")
public class FeeInstallment extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "school_id", nullable = false)
    private School school;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "student_fee_plan_id", nullable = false)
    private StudentFeePlan studentFeePlan;

    /** The structure component this installment bills for. */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "component_id", nullable = false)
    private FeeStructureComponent component;

    /** 1-based sequence within the component. */
    @Column(name = "installment_no", nullable = false)
    private int installmentNo;

    @Column(name = "due_date", nullable = false)
    private LocalDate dueDate;

    @Column(name = "amount", nullable = false, precision = 10, scale = 2)
    private BigDecimal amount;

    @Convert(converter = InstallmentStatus.InstallmentStatusConverter.class)
    @Column(name = "status", nullable = false)
    private InstallmentStatus status = InstallmentStatus.PENDING;

    @Column(name = "paid_amount", nullable = false, precision = 10, scale = 2)
    private BigDecimal paidAmount = BigDecimal.ZERO;

    public FeeInstallment() {
        // JPA
    }

    /** What is still owed. Clamped at zero so historical over-payment cannot go negative. */
    public BigDecimal outstanding() {
        BigDecimal remaining = amount.subtract(paidAmount).setScale(2, RoundingMode.HALF_UP);
        return remaining.signum() < 0 ? BigDecimal.ZERO.setScale(2) : remaining;
    }

    public boolean isSettled() {
        return paidAmount.compareTo(amount) >= 0;
    }

    /**
     * Credits an allocation and promotes the status when fully covered.
     *
     * <p>An installment that was {@code Overdue} and is only part-paid stays
     * {@code Overdue} — being late is not undone by a partial payment.
     */
    public void applyPayment(BigDecimal credited) {
        this.paidAmount = paidAmount.add(credited).setScale(2, RoundingMode.HALF_UP);
        if (isSettled()) {
            this.status = InstallmentStatus.PAID;
        }
    }

    /** Marks an unpaid installment overdue once its due date has passed. */
    public boolean markOverdueIfDue(LocalDate asOf) {
        if (status == InstallmentStatus.PENDING && dueDate.isBefore(asOf)) {
            this.status = InstallmentStatus.OVERDUE;
            return true;
        }
        return false;
    }

    public School getSchool() { return school; }
    public void setSchool(School school) { this.school = school; }

    public StudentFeePlan getStudentFeePlan() { return studentFeePlan; }
    public void setStudentFeePlan(StudentFeePlan studentFeePlan) { this.studentFeePlan = studentFeePlan; }

    public FeeStructureComponent getComponent() { return component; }
    public void setComponent(FeeStructureComponent component) { this.component = component; }

    public int getInstallmentNo() { return installmentNo; }
    public void setInstallmentNo(int installmentNo) { this.installmentNo = installmentNo; }

    public LocalDate getDueDate() { return dueDate; }
    public void setDueDate(LocalDate dueDate) { this.dueDate = dueDate; }

    public BigDecimal getAmount() { return amount; }
    public void setAmount(BigDecimal amount) { this.amount = amount; }

    public InstallmentStatus getStatus() { return status; }
    public void setStatus(InstallmentStatus status) { this.status = status; }

    public BigDecimal getPaidAmount() { return paidAmount; }
    public void setPaidAmount(BigDecimal paidAmount) { this.paidAmount = paidAmount; }
}
