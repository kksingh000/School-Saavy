package com.schoolsaavy.fees.service;

import com.schoolsaavy.fees.domain.FeeInstallment;
import com.schoolsaavy.fees.event.FeeEvents;
import com.schoolsaavy.fees.repository.FeeInstallmentRepository;
import com.schoolsaavy.identity.domain.Student;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;

/**
 * The five scheduled fee sweeps — counterparts of {@code fees:check-due},
 * {@code fees:check-overdue} and {@code fees:check-due-tomorrow}.
 *
 * <p>Source schedule, reproduced exactly:
 * <pre>{@code
 * fees:check-due --days=0                        dailyAt 08:00
 * fees:check-due --days=3                        dailyAt 09:00
 * fees:check-overdue --min-days=1 --max-days=90  dailyAt 10:00
 * fees:check-due --days=1                        dailyAt 17:00
 * fees:check-due-tomorrow                        dailyAt 18:00
 * }</pre>
 *
 * <p>Note the overlap the source ships with: {@code --days=1} at 17:00 and
 * {@code check-due-tomorrow} at 18:00 select the <em>same</em> installments an
 * hour apart, differing only in which event they raise. Both are kept — parents
 * receive both messages today, and silently dropping one would change what they
 * get. Flagged as A28 rather than fixed.
 *
 * <h2>A27 / D-034 — installments never became Overdue</h2>
 * Nothing in the source ever moves a {@code Pending} installment to
 * {@code Overdue}. The status is chosen once, at generation
 * ({@code GenerateStudentFeeInstallments}: {@code $dueDate->isPast() ? 'Overdue' :
 * 'Pending'}), and never revisited. Since installments are generated ahead of
 * their due dates, essentially every row stays {@code Pending} forever — which is
 * why {@code total_overdue_amount} in the consolidated dues view is almost always
 * zero no matter how far past due a student is.
 *
 * <p>{@link #markOverdue()} closes that, running before the reminders each day.
 * The reminder queries therefore match on <em>both</em> {@code Pending} and
 * {@code Overdue}: the source filtered on {@code 'pending'} alone and got away
 * with it only because the status never changed. Filtering on one status after
 * fixing the transition would silence every overdue reminder.
 */
@Service
public class FeeReminderScheduler {

    private static final Logger log = LoggerFactory.getLogger(FeeReminderScheduler.class);

    private final FeeInstallmentRepository installmentRepository;
    private final ApplicationEventPublisher events;

    public FeeReminderScheduler(FeeInstallmentRepository installmentRepository,
                                ApplicationEventPublisher events) {
        this.installmentRepository = installmentRepository;
        this.events = events;
    }

    // --- status maintenance --------------------------------------------------

    /**
     * Flags installments whose due date has passed — the A27 fix.
     *
     * <p>Runs at 07:30, ahead of the day's first reminder, so every sweep that
     * follows sees accurate statuses.
     */
    @Scheduled(cron = "0 30 7 * * *", zone = "${APP_TIMEZONE:UTC}")
    @SchedulerLock(name = "fees-mark-overdue", lockAtMostFor = "PT20M", lockAtLeastFor = "PT10S")
    @Transactional
    public int markOverdue() {
        int changed = installmentRepository.markOverdue(LocalDate.now());
        if (changed > 0) {
            log.info("Marked {} installment(s) overdue", changed);
        }
        return changed;
    }

    // --- due reminders -------------------------------------------------------

    /** {@code fees:check-due --days=0} — final reminder on the due date. */
    @Scheduled(cron = "0 0 8 * * *", zone = "${APP_TIMEZONE:UTC}")
    @SchedulerLock(name = "fees-check-due-0", lockAtMostFor = "PT30M", lockAtLeastFor = "PT10S")
    public void checkDueToday() {
        checkDue(0);
    }

    /** {@code fees:check-due --days=3} — first advance warning. */
    @Scheduled(cron = "0 0 9 * * *", zone = "${APP_TIMEZONE:UTC}")
    @SchedulerLock(name = "fees-check-due-3", lockAtMostFor = "PT30M", lockAtLeastFor = "PT10S")
    public void checkDueInThreeDays() {
        checkDue(3);
    }

    /** {@code fees:check-due --days=1} — urgent reminder the day before. */
    @Scheduled(cron = "0 0 17 * * *", zone = "${APP_TIMEZONE:UTC}")
    @SchedulerLock(name = "fees-check-due-1", lockAtMostFor = "PT30M", lockAtLeastFor = "PT10S")
    public void checkDueTomorrowAdvance() {
        checkDue(1);
    }

    /**
     * {@code fees:check-due-tomorrow} — the evening reminder.
     *
     * <p>Selects the same rows as the 17:00 sweep (A28); it raises
     * {@code PaymentDueTomorrow} where that one raises {@code FeeInstallmentDue}.
     */
    @Scheduled(cron = "0 0 18 * * *", zone = "${APP_TIMEZONE:UTC}")
    @SchedulerLock(name = "fees-check-due-tomorrow", lockAtMostFor = "PT30M", lockAtLeastFor = "PT10S")
    @Transactional(readOnly = true)
    public int checkDueTomorrow() {
        LocalDate tomorrow = LocalDate.now().plusDays(1);
        int raised = 0;

        for (FeeInstallment installment : installmentRepository.findDueOn(tomorrow)) {
            Student student = studentOf(installment);
            if (student == null) {
                continue;
            }
            events.publishEvent(new FeeEvents.PaymentDueTomorrow(
                    installment.getSchool().getId(), student.getId(), installment.getId(),
                    installment.outstanding(), installment.getDueDate()));
            raised++;
        }

        log.info("Due-tomorrow sweep raised {} event(s) for {}", raised, tomorrow);
        return raised;
    }

    /**
     * Raises {@code FeeInstallmentDue} for everything falling due in {@code days}.
     *
     * <p>Package-visible return so tests can assert the count without going
     * through the cron trigger.
     */
    @Transactional(readOnly = true)
    public int checkDue(int daysAhead) {
        LocalDate target = LocalDate.now().plusDays(daysAhead);
        int raised = 0;

        for (FeeInstallment installment : installmentRepository.findDueOn(target)) {
            Student student = studentOf(installment);
            if (student == null) {
                // The source logs this and continues; an orphaned installment
                // should not abort the whole sweep.
                log.warn("Installment {} has no student; skipping", installment.getId());
                continue;
            }
            events.publishEvent(new FeeEvents.FeeInstallmentDue(
                    installment.getSchool().getId(), student.getId(), installment.getId(),
                    installment.outstanding(), installment.getDueDate(), daysAhead));
            raised++;
        }

        log.info("Fee-due sweep (+{}d, {}) raised {} event(s)", daysAhead, target, raised);
        return raised;
    }

    // --- overdue -------------------------------------------------------------

    /**
     * {@code fees:check-overdue --min-days=1 --max-days=90}.
     *
     * <p>The bounds are configurable but default to the scheduled values. The
     * 90-day ceiling is a deliberate floor on how far back to chase, not a
     * performance guard — beyond it the source stops notifying entirely.
     */
    @Scheduled(cron = "0 0 10 * * *", zone = "${APP_TIMEZONE:UTC}")
    @SchedulerLock(name = "fees-check-overdue", lockAtMostFor = "PT30M", lockAtLeastFor = "PT10S")
    public void checkOverdueScheduled() {
        checkOverdue(1, 90);
    }

    @Transactional(readOnly = true)
    public int checkOverdue(int minDays, int maxDays) {
        LocalDate today = LocalDate.now();
        // Exclusive of today, inclusive of the far bound — `due_date < today and
        // due_date >= today - maxDays`.
        LocalDate from = today.minusDays(maxDays);
        LocalDate to = today.minusDays(1);

        int raised = 0;
        List<FeeInstallment> overdue = installmentRepository.findOverdueBetween(from, to);

        for (FeeInstallment installment : overdue) {
            Student student = studentOf(installment);
            if (student == null) {
                log.warn("Overdue installment {} has no student; skipping", installment.getId());
                continue;
            }

            long daysOverdue = ChronoUnit.DAYS.between(installment.getDueDate(), today);
            if (daysOverdue < minDays) {
                // Preserved from the source, which filters in PHP after the query.
                continue;
            }

            events.publishEvent(new FeeEvents.PaymentOverdue(
                    installment.getSchool().getId(), student.getId(), installment.getId(),
                    installment.outstanding(), installment.getDueDate(), daysOverdue));
            raised++;
        }

        log.info("Overdue sweep ({}–{} days) raised {} event(s) from {} candidate(s)",
                minDays, maxDays, raised, overdue.size());
        return raised;
    }

    private static Student studentOf(FeeInstallment installment) {
        return installment.getStudentFeePlan() == null
                ? null
                : installment.getStudentFeePlan().getStudent();
    }
}
