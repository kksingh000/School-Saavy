package com.schoolsaavy.fees.service;

import com.schoolsaavy.fees.domain.FeeInstallment;
import com.schoolsaavy.fees.domain.StudentFeePlan;
import com.schoolsaavy.fees.event.FeeEvents;
import com.schoolsaavy.fees.repository.FeeInstallmentRepository;
import com.schoolsaavy.identity.domain.School;
import com.schoolsaavy.identity.domain.Student;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Pins which installments each scheduled sweep selects, and which event it raises.
 *
 * <p>These are the jobs that mail parents about money, so the window boundaries
 * matter: an off-by-one either nags a parent a day early or misses the reminder
 * entirely.
 */
class FeeReminderSchedulerTest {

    private FeeInstallmentRepository repository;
    private org.springframework.context.ApplicationEventPublisher events;
    private FeeReminderScheduler scheduler;

    /**
     * {@code School} and {@code Student} keep JPA's protected no-arg constructor,
     * so they are stubbed rather than built — widening a production constructor to
     * suit a test would weaken the entity for no gain, and the scheduler only ever
     * reads their ids.
     *
     * <p>Both are stubbed here rather than inside {@link #installment}: a helper
     * that calls {@code when()} cannot be invoked from inside another
     * {@code when(...)} argument list without tripping Mockito's unfinished-stubbing
     * detector.
     */
    private School school;
    private Student student;

    @BeforeEach
    void setUp() {
        repository = mock(FeeInstallmentRepository.class);
        events = mock(org.springframework.context.ApplicationEventPublisher.class);
        scheduler = new FeeReminderScheduler(repository, events);

        school = mock(School.class);
        when(school.getId()).thenReturn(1L);
        student = mock(Student.class);
        when(student.getId()).thenReturn(101L);
    }

    private FeeInstallment installment(long id, LocalDate dueDate,
                                       String amount, String paid, boolean withStudent) {
        FeeInstallment i = new FeeInstallment();
        i.setId(id);
        i.setSchool(school);
        i.setDueDate(dueDate);
        i.setAmount(new BigDecimal(amount));
        i.setPaidAmount(new BigDecimal(paid));

        if (withStudent) {
            StudentFeePlan plan = new StudentFeePlan();
            plan.setStudent(student);
            i.setStudentFeePlan(plan);
        }
        return i;
    }

    @Nested
    @DisplayName("Due reminders")
    class DueReminders {

        @Test
        @DisplayName("--days=3 looks exactly three days ahead")
        void threeDaysAhead() {
            LocalDate target = LocalDate.now().plusDays(3);
            when(repository.findDueOn(target))
                    .thenReturn(List.of(installment(1, target, "1000", "0", true)));

            assertThat(scheduler.checkDue(3)).isEqualTo(1);
            verify(repository).findDueOn(target);
        }

        @Test
        @DisplayName("--days=0 looks at today, not tomorrow")
        void today() {
            LocalDate today = LocalDate.now();
            when(repository.findDueOn(today))
                    .thenReturn(List.of(installment(1, today, "1000", "0", true)));

            assertThat(scheduler.checkDue(0)).isEqualTo(1);
            verify(repository).findDueOn(today);
        }

        @Test
        @DisplayName("the event carries the outstanding balance, not the full amount")
        void carriesOutstanding() {
            LocalDate target = LocalDate.now().plusDays(1);
            // 1000 billed, 400 already paid -> only 600 is still owed.
            when(repository.findDueOn(target))
                    .thenReturn(List.of(installment(1, target, "1000", "400", true)));

            scheduler.checkDue(1);

            var captor = ArgumentCaptor.forClass(FeeEvents.FeeInstallmentDue.class);
            verify(events).publishEvent(captor.capture());

            assertThat(captor.getValue().amountDue())
                    .as("reminding a parent of 1000 when they owe 600 would be wrong")
                    .isEqualByComparingTo("600.00");
            assertThat(captor.getValue().daysUntilDue()).isEqualTo(1);
        }

        @Test
        @DisplayName("an installment with no student is skipped, not fatal")
        void orphanedInstallment() {
            LocalDate target = LocalDate.now().plusDays(3);
            when(repository.findDueOn(target)).thenReturn(List.of(
                    installment(1, target, "1000", "0", false),
                    installment(2, target, "500", "0", true)));

            assertThat(scheduler.checkDue(3))
                    .as("the good row must still be processed")
                    .isEqualTo(1);
        }

        @Test
        @DisplayName("check-due-tomorrow raises PaymentDueTomorrow, not FeeInstallmentDue")
        void tomorrowRaisesItsOwnEvent() {
            LocalDate tomorrow = LocalDate.now().plusDays(1);
            when(repository.findDueOn(tomorrow))
                    .thenReturn(List.of(installment(1, tomorrow, "1000", "0", true)));

            assertThat(scheduler.checkDueTomorrow()).isEqualTo(1);
            verify(events).publishEvent(any(FeeEvents.PaymentDueTomorrow.class));
        }

        @Test
        @DisplayName("A28: the 17:00 and 18:00 sweeps select the same day")
        void overlappingSweeps() {
            LocalDate tomorrow = LocalDate.now().plusDays(1);
            when(repository.findDueOn(tomorrow))
                    .thenReturn(List.of(installment(1, tomorrow, "1000", "0", true)));

            scheduler.checkDue(1);
            scheduler.checkDueTomorrow();

            // Documented rather than fixed: parents get both messages today, and
            // dropping one would change what they receive.
            verify(events).publishEvent(any(FeeEvents.FeeInstallmentDue.class));
            verify(events).publishEvent(any(FeeEvents.PaymentDueTomorrow.class));
        }
    }

    @Nested
    @DisplayName("Overdue sweep")
    class Overdue {

        @Test
        @DisplayName("the window is yesterday back to max-days, excluding today")
        void windowBounds() {
            LocalDate today = LocalDate.now();
            when(repository.findOverdueBetween(any(), any())).thenReturn(List.of());

            scheduler.checkOverdue(1, 90);

            verify(repository).findOverdueBetween(
                    eq(today.minusDays(90)),
                    eq(today.minusDays(1)));
        }

        @Test
        @DisplayName("min-days filters out installments not yet overdue enough")
        void minDaysFilter() {
            LocalDate today = LocalDate.now();
            when(repository.findOverdueBetween(any(), any())).thenReturn(List.of(
                    installment(1, today.minusDays(2), "1000", "0", true),    // 2 days
                    installment(2, today.minusDays(10), "1000", "0", true))); // 10 days

            assertThat(scheduler.checkOverdue(5, 90))
                    .as("only the 10-day-overdue row clears a 5-day threshold")
                    .isEqualTo(1);
        }

        @Test
        @DisplayName("days overdue is positive and whole")
        void daysOverduePositive() {
            LocalDate today = LocalDate.now();
            when(repository.findOverdueBetween(any(), any()))
                    .thenReturn(List.of(installment(1, today.minusDays(7), "1000", "0", true)));

            scheduler.checkOverdue(1, 90);

            var captor = ArgumentCaptor.forClass(FeeEvents.PaymentOverdue.class);
            verify(events).publishEvent(captor.capture());
            assertThat(captor.getValue().daysOverdue()).isEqualTo(7L);
        }

        @Test
        @DisplayName("nothing overdue raises nothing")
        void quietDay() {
            when(repository.findOverdueBetween(any(), any())).thenReturn(List.of());

            assertThat(scheduler.checkOverdue(1, 90)).isZero();
            verify(events, never()).publishEvent(any(FeeEvents.PaymentOverdue.class));
        }
    }

    @Nested
    @DisplayName("A27 — the overdue transition the source never performs")
    class MarkOverdue {

        @Test
        @DisplayName("the sweep flags installments as of today")
        void marksAsOfToday() {
            when(repository.markOverdue(LocalDate.now())).thenReturn(4);

            assertThat(scheduler.markOverdue()).isEqualTo(4);
            verify(repository).markOverdue(LocalDate.now());
        }
    }
}
