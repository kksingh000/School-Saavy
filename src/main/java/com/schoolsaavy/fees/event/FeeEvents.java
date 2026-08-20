package com.schoolsaavy.fees.event;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * Domain events raised by the fee module.
 *
 * <p>Counterparts of {@code App\Events\FeeManagement\*}. Published through
 * {@code ApplicationEventPublisher} and consumed by
 * {@code @TransactionalEventListener(phase = AFTER_COMMIT)} — the source fires
 * {@code PaymentReceived} explicitly after {@code DB::commit()}, so a rolled-back
 * payment never tells a parent money arrived.
 *
 * <p><b>Listeners land in Module 7</b>, which owns notifications and FCM.
 *
 * <p>Events carry ids and values, not entities: the listener runs after commit,
 * possibly on another thread, where a detached entity's lazy associations fail.
 */
public final class FeeEvents {

    private FeeEvents() {
    }

    /** Money received — {@code PaymentReceived}. */
    public record PaymentReceived(
            Long schoolId,
            Long studentId,
            Long paymentId,
            BigDecimal amount,
            LocalDateTime paidAt
    ) {}

    /**
     * An installment is approaching its due date — {@code FeeInstallmentDue}.
     *
     * <p>Raised by the reminder sweeps at 3 days, 1 day and 0 days out.
     */
    public record FeeInstallmentDue(
            Long schoolId,
            Long studentId,
            Long installmentId,
            BigDecimal amountDue,
            LocalDate dueDate,
            int daysUntilDue
    ) {}

    /** An installment fell due tomorrow — {@code PaymentDueTomorrow}. */
    public record PaymentDueTomorrow(
            Long schoolId,
            Long studentId,
            Long installmentId,
            BigDecimal amountDue,
            LocalDate dueDate
    ) {}

    /** An installment is past its due date and unpaid — {@code PaymentOverdue}. */
    public record PaymentOverdue(
            Long schoolId,
            Long studentId,
            Long installmentId,
            BigDecimal amountDue,
            LocalDate dueDate,
            long daysOverdue
    ) {}
}
