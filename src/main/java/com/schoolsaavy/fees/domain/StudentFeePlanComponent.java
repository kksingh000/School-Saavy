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
 * {@code student_fee_plan_components} — which of a structure's components apply
 * to one student, and at what price.
 *
 * <p>Required components are attached automatically; optional ones only when
 * selected. {@link #customAmount} lets a school override the price for an
 * individual student (a concession or a surcharge) without altering the shared
 * structure.
 *
 * <p>{@link #active} being false excludes the component from installment
 * generation entirely — that is how a student opts out of, say, transport.
 */
@Entity
@Table(name = "student_fee_plan_components")
public class StudentFeePlanComponent extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "student_fee_plan_id", nullable = false)
    private StudentFeePlan studentFeePlan;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "component_id", nullable = false)
    private FeeStructureComponent component;

    @Column(name = "is_active", nullable = false)
    private boolean active = true;

    /** Per-student override of the component's annual amount. Null means use the structure's. */
    @Column(name = "custom_amount", precision = 10, scale = 2)
    private BigDecimal customAmount;

    public StudentFeePlanComponent() {
        // JPA
    }

    /** The amount to bill: the override when set, otherwise the structure's. */
    public BigDecimal effectiveAmount() {
        if (customAmount != null) {
            return customAmount;
        }
        return component == null ? BigDecimal.ZERO : component.getAmount();
    }

    public StudentFeePlan getStudentFeePlan() { return studentFeePlan; }
    public void setStudentFeePlan(StudentFeePlan studentFeePlan) { this.studentFeePlan = studentFeePlan; }

    public FeeStructureComponent getComponent() { return component; }
    public void setComponent(FeeStructureComponent component) { this.component = component; }

    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }

    public BigDecimal getCustomAmount() { return customAmount; }
    public void setCustomAmount(BigDecimal customAmount) { this.customAmount = customAmount; }
}
