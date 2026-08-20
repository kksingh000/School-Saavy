package com.schoolsaavy.fees.domain;

import com.schoolsaavy.common.persistence.BaseEntity;
import com.schoolsaavy.identity.domain.School;
import com.schoolsaavy.identity.domain.Student;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * {@code payments} — money received from a family.
 *
 * <p>This is the <strong>live</strong> payment table, driven by
 * {@code FeeManagementController}. The legacy {@code fee_payments} table is
 * reachable only through routes commented out in the source (A3 / D-011) and is
 * not mapped.
 *
 * <p>A payment is recorded against a <em>student</em>, not against a particular
 * installment; {@link PaymentAllocation} rows then spread it across what is owed.
 *
 * <p>No soft deletes.
 */
@Entity
@Table(name = "payments")
public class Payment extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "school_id", nullable = false)
    private School school;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "student_id", nullable = false)
    private Student student;

    @Column(name = "amount", nullable = false, precision = 10, scale = 2)
    private BigDecimal amount;

    @Convert(converter = PaymentMethod.PaymentMethodConverter.class)
    @Column(name = "method", nullable = false)
    private PaymentMethod method;

    /** {@code DATETIME}, not {@code DATE} — payments carry a time of day. */
    @Column(name = "date", nullable = false)
    private LocalDateTime date;

    @Convert(converter = PaymentStatus.PaymentStatusConverter.class)
    @Column(name = "status", nullable = false)
    private PaymentStatus status = PaymentStatus.SUCCESS;

    @Column(name = "transaction_id")
    private String transactionId;

    @Column(name = "notes", columnDefinition = "text")
    private String notes;

    public Payment() {
        // JPA
    }

    public School getSchool() { return school; }
    public void setSchool(School school) { this.school = school; }

    public Student getStudent() { return student; }
    public void setStudent(Student student) { this.student = student; }

    public BigDecimal getAmount() { return amount; }
    public void setAmount(BigDecimal amount) { this.amount = amount; }

    public PaymentMethod getMethod() { return method; }
    public void setMethod(PaymentMethod method) { this.method = method; }

    public LocalDateTime getDate() { return date; }
    public void setDate(LocalDateTime date) { this.date = date; }

    public PaymentStatus getStatus() { return status; }
    public void setStatus(PaymentStatus status) { this.status = status; }

    public String getTransactionId() { return transactionId; }
    public void setTransactionId(String transactionId) { this.transactionId = transactionId; }

    public String getNotes() { return notes; }
    public void setNotes(String notes) { this.notes = notes; }
}
