package com.schoolsaavy.fees.domain;

import com.schoolsaavy.common.persistence.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.math.BigDecimal;

/**
 * {@code payment_allocations} — how much of a payment was credited to which
 * installment.
 *
 * <p>The audit trail for the money: one payment produces several of these,
 * oldest installment first. Together they explain every change to
 * {@code fee_installments.paid_amount}.
 *
 * <p>Note the FK column is {@code installment_id}, not {@code fee_installment_id} —
 * the legacy {@code fee_allocations} table uses the longer name. The two tables
 * are not interchangeable.
 */
@Entity
@Table(name = "payment_allocations")
public class PaymentAllocation extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "payment_id", nullable = false)
    private Payment payment;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "installment_id", nullable = false)
    private FeeInstallment installment;

    @Column(name = "amount", nullable = false, precision = 10, scale = 2)
    private BigDecimal amount;

    public PaymentAllocation() {
        // JPA
    }

    public PaymentAllocation(Payment payment, FeeInstallment installment, BigDecimal amount) {
        this.payment = payment;
        this.installment = installment;
        this.amount = amount;
    }

    public Payment getPayment() { return payment; }
    public void setPayment(Payment payment) { this.payment = payment; }

    public FeeInstallment getInstallment() { return installment; }
    public void setInstallment(FeeInstallment installment) { this.installment = installment; }

    public BigDecimal getAmount() { return amount; }
    public void setAmount(BigDecimal amount) { this.amount = amount; }
}
