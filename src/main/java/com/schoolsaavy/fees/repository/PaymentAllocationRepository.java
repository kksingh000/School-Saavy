package com.schoolsaavy.fees.repository;

import com.schoolsaavy.fees.domain.PaymentAllocation;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

/** {@code payment_allocations} — the audit trail for allocated money. */
public interface PaymentAllocationRepository extends JpaRepository<PaymentAllocation, Long> {

    @EntityGraph(attributePaths = {"installment", "installment.component"})
    List<PaymentAllocation> findByPaymentId(Long paymentId);

    List<PaymentAllocation> findByInstallmentId(Long installmentId);

    /**
     * Whether a payment has already been allocated.
     *
     * <p>The idempotency guard behind D-006: the source's retry re-ran the whole
     * allocation loop and double-credited installments it had already paid down.
     */
    boolean existsByPaymentId(Long paymentId);

    /** Blocks deleting a fee plan whose installments have received money. */
    @Query("""
           select count(a) > 0 from PaymentAllocation a
           where a.installment.studentFeePlan.id = :planId
           """)
    boolean existsForPlan(@Param("planId") Long planId);
}
