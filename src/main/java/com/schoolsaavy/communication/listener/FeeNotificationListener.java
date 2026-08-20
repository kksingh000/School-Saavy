package com.schoolsaavy.communication.listener;

import com.schoolsaavy.communication.domain.NotificationPriority;
import com.schoolsaavy.communication.domain.NotificationType;
import com.schoolsaavy.communication.service.NotificationComposer;
import com.schoolsaavy.fees.event.FeeEvents;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.math.BigDecimal;
import java.text.NumberFormat;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Turns fee events into parent notifications.
 *
 * <p>Ports the four listeners in {@code app/Listeners/FeeManagement} together with
 * the jobs they dispatch — {@code SendFeeDueJob}, {@code SendPaymentConfirmJob},
 * {@code SendPaymentOverdueJob}, {@code SendPaymentReminderJob}. Titles, bodies,
 * types and priorities are reproduced verbatim, emoji included, because parents
 * recognise them.
 *
 * <h2>After commit, off the request thread</h2>
 * {@code AFTER_COMMIT} means a rolled-back payment never tells a parent money
 * arrived — the ordering the source achieves by firing the event after
 * {@code DB::commit()}. {@code @Async} keeps a slow FCM round trip off the thread
 * that recorded the payment, which is what the source's queue was for.
 *
 * <p>A failure here is logged and swallowed. A notification that could not be sent
 * must not roll back a payment that already committed, and there is nothing left to
 * roll back anyway.
 */
@Component
public class FeeNotificationListener {

    private static final Logger log = LoggerFactory.getLogger(FeeNotificationListener.class);

    private static final DateTimeFormatter DISPLAY_DATE = DateTimeFormatter.ofPattern("dd MMM yyyy");
    private static final DateTimeFormatter ISO_DATE = DateTimeFormatter.ISO_LOCAL_DATE;

    private final NotificationComposer composer;

    public FeeNotificationListener(NotificationComposer composer) {
        this.composer = composer;
    }

    /** {@code SendFeeDueNotification} → {@code SendFeeDueJob}. */
    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onInstallmentDue(FeeEvents.FeeInstallmentDue event) {
        safely("fee due", event.installmentId(), () -> {
            Map<String, Object> data = feeData(event.installmentId(), event.amountDue());
            data.put("due_date", event.dueDate().format(ISO_DATE));
            data.put("days_until_due", event.daysUntilDue());
            data.put("notification_type", "fee_due");

            composer.notifyParentsOf(event.schoolId(), event.studentId(),
                    new NotificationComposer.Message(
                            NotificationType.FEE,
                            NotificationPriority.HIGH,
                            "💸 Fee Due",
                            "Fee installment of " + money(event.amountDue()) + " is due on "
                                    + event.dueDate().format(DISPLAY_DATE)
                                    + ". Please make payment to avoid late charges.",
                            "/fees/installments/" + event.installmentId(),
                            data));
        });
    }

    /** {@code SendPaymentReminderNotification} → {@code SendPaymentReminderJob}. */
    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onDueTomorrow(FeeEvents.PaymentDueTomorrow event) {
        safely("payment reminder", event.installmentId(), () -> {
            Map<String, Object> data = feeData(event.installmentId(), event.amountDue());
            data.put("due_date", event.dueDate().format(ISO_DATE));
            data.put("notification_type", "payment_reminder");

            composer.notifyParentsOf(event.schoolId(), event.studentId(),
                    new NotificationComposer.Message(
                            NotificationType.FEE,
                            NotificationPriority.HIGH,
                            "⏰ Payment Reminder",
                            "Fee payment of " + money(event.amountDue()) + " is due tomorrow ("
                                    + event.dueDate().format(DISPLAY_DATE) + ").",
                            "/fees/installments/" + event.installmentId(),
                            data));
        });
    }

    /** {@code SendPaymentOverdueNotification} → {@code SendPaymentOverdueJob}. */
    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onOverdue(FeeEvents.PaymentOverdue event) {
        safely("payment overdue", event.installmentId(), () -> {
            Map<String, Object> data = feeData(event.installmentId(), event.amountDue());
            data.put("due_date", event.dueDate().format(ISO_DATE));
            data.put("days_overdue", event.daysOverdue());
            data.put("notification_type", "payment_overdue");

            composer.notifyParentsOf(event.schoolId(), event.studentId(),
                    new NotificationComposer.Message(
                            NotificationType.FEE,
                            // The one fee notification the source marks urgent.
                            NotificationPriority.URGENT,
                            "🚨 Payment Overdue",
                            "Fee payment of " + money(event.amountDue()) + " is overdue by "
                                    + event.daysOverdue() + " day(s) (Due: "
                                    + event.dueDate().format(DISPLAY_DATE)
                                    + "). Please pay immediately to avoid penalties.",
                            "/fees/installments/" + event.installmentId(),
                            data));
        });
    }

    /** {@code SendPaymentConfirmation} → {@code SendPaymentConfirmJob}. */
    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onPaymentReceived(FeeEvents.PaymentReceived event) {
        safely("payment confirmation", event.paymentId(), () -> {
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("payment_id", event.paymentId());
            data.put("amount", event.amount());
            data.put("paid_at", event.paidAt());
            data.put("notification_type", "payment_received");

            composer.notifyParentsOf(event.schoolId(), event.studentId(),
                    new NotificationComposer.Message(
                            NotificationType.FEE,
                            NotificationPriority.NORMAL,
                            "✅ Payment Received",
                            "Your payment of " + money(event.amount())
                                    + " has been received. Thank you.",
                            "/fees/payments/" + event.paymentId(),
                            data));
        });
    }

    // --- helpers -------------------------------------------------------------

    private static Map<String, Object> feeData(Long installmentId, BigDecimal amount) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("installment_id", installmentId);
        data.put("remaining_amount", amount);
        return data;
    }

    /**
     * Formats an amount as rupees, matching the source's {@code ₹} prefix and
     * {@code number_format($amount, 2)}.
     */
    private static String money(BigDecimal amount) {
        NumberFormat format = NumberFormat.getNumberInstance(Locale.of("en", "IN"));
        format.setMinimumFractionDigits(2);
        format.setMaximumFractionDigits(2);
        return "₹" + format.format(amount == null ? BigDecimal.ZERO : amount);
    }

    /**
     * Runs a notification, logging and swallowing any failure.
     *
     * <p>The transaction that raised the event has already committed. Letting an
     * exception escape would achieve nothing except a stack trace on a thread
     * nobody is watching.
     */
    private void safely(String what, Long id, Runnable action) {
        try {
            action.run();
        } catch (RuntimeException e) {
            log.error("Failed to send {} notification for {}", what, id, e);
        }
    }
}
