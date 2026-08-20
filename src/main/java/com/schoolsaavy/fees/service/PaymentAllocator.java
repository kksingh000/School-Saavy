package com.schoolsaavy.fees.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;

/**
 * Decides how a payment is spread across outstanding installments — the
 * arithmetic from {@code App\Jobs\AllocatePayment}, extracted as a pure function.
 *
 * <p>The rule is oldest-due-date-first: the payment pays down each outstanding
 * installment in turn until it runs out. Anything left over stays unallocated —
 * the source does not create a credit balance, and neither does this.
 *
 * <p>Separated from the job so the money maths is testable without a database,
 * and so the transactional/idempotency concerns (D-006) live in one place and the
 * calculation in another.
 */
public final class PaymentAllocator {

    private static final int MONEY_SCALE = 2;

    private PaymentAllocator() {
    }

    /**
     * An outstanding installment, as far as allocation cares.
     *
     * @param installmentId the row to credit
     * @param amount        what the installment is for
     * @param paidAmount    what has already been paid against it
     */
    public record Outstanding(Long installmentId, BigDecimal amount, BigDecimal paidAmount) {

        /** What is still owed. Never negative, even if over-paid historically. */
        public BigDecimal due() {
            BigDecimal remaining = amount.subtract(paidAmount).setScale(MONEY_SCALE, RoundingMode.HALF_UP);
            return remaining.signum() < 0 ? BigDecimal.ZERO.setScale(MONEY_SCALE) : remaining;
        }
    }

    /**
     * How much of a payment to credit to one installment.
     *
     * @param fullyPaid whether this allocation settles the installment, which is
     *                  what flips its status to {@code Paid}
     */
    public record Allocation(Long installmentId, BigDecimal amount, boolean fullyPaid) {
    }

    /** The outcome of spreading a payment. */
    public record Result(List<Allocation> allocations, BigDecimal unallocated) {
    }

    /**
     * Spreads {@code paymentAmount} across {@code outstanding}, oldest first.
     *
     * <p>Callers must supply the installments already ordered by due date; the
     * ordering is the business rule and belongs in the query, not here.
     */
    public static Result allocate(BigDecimal paymentAmount, List<Outstanding> outstanding) {
        List<Allocation> allocations = new ArrayList<>();

        BigDecimal remaining = paymentAmount == null
                ? BigDecimal.ZERO.setScale(MONEY_SCALE)
                : paymentAmount.setScale(MONEY_SCALE, RoundingMode.HALF_UP);

        if (remaining.signum() <= 0 || outstanding == null) {
            return new Result(allocations, remaining.max(BigDecimal.ZERO.setScale(MONEY_SCALE)));
        }

        for (Outstanding installment : outstanding) {
            if (remaining.signum() <= 0) {
                break;
            }

            BigDecimal due = installment.due();
            if (due.signum() <= 0) {
                continue;   // already settled; nothing to credit
            }

            BigDecimal credited = remaining.min(due);
            allocations.add(new Allocation(
                    installment.installmentId(),
                    credited,
                    // Fully paid when this allocation covers the whole outstanding
                    // balance — that is what promotes the row to `Paid`.
                    credited.compareTo(due) >= 0));

            remaining = remaining.subtract(credited);
        }

        // Any surplus is simply not allocated. The source logs it and moves on;
        // there is no credit-balance concept in the schema.
        return new Result(allocations, remaining);
    }

    /** Total credited by an allocation result — used by tests and reconciliation. */
    public static BigDecimal totalAllocated(Result result) {
        return result.allocations().stream()
                .map(Allocation::amount)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(MONEY_SCALE, RoundingMode.HALF_UP);
    }
}
