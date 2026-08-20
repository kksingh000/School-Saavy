package com.schoolsaavy.fees.service;

import com.schoolsaavy.fees.domain.FeeFrequency;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * Works out the installment schedule for one fee component — the arithmetic
 * extracted from {@code FeeManagementService::generateInstallments()}.
 *
 * <p>Pure and side-effect free, because this is the calculation that decides what
 * every family is billed. It is unit-tested directly rather than only through the
 * service.
 *
 * <h2>The amount is annual (D-009)</h2>
 * A component's {@code amount} is divided by the frequency's installment count:
 * <pre>
 * Monthly   12,000  ->  12 x 1,000     (one per month)
 * Quarterly 12,000  ->   4 x 3,000     (one per quarter)
 * Yearly    12,000  ->   1 x 12,000
 * One-Time  12,000  ->   1 x 12,000    (D-008 — the source generates none)
 * </pre>
 *
 * <h2>Known residual: the division does not always sum back (A9)</h2>
 * {@code 10,000 / 12} is {@code 833.33}, and twelve of those total
 * {@code 9,999.96} — four paise short. The source has the same shortfall (PHP
 * floats persisted into {@code DECIMAL(10,2)}), and it is <strong>preserved</strong>:
 * absorbing the remainder into the final installment would change what existing
 * plans bill, and historical totals would stop reconciling.
 *
 * <p>{@link #withRemainderOnLast} implements the corrected behaviour and is
 * deliberately <em>not</em> wired in — it is there so the fix is a one-line change
 * if the owner decides to take it.
 */
public final class InstallmentSchedule {

    /** {@code DECIMAL(10,2)} — money is always two places. */
    private static final int MONEY_SCALE = 2;

    private InstallmentSchedule() {
    }

    /**
     * One scheduled installment.
     *
     * @param number   1-based sequence within the component
     * @param dueDate  when it falls due
     * @param amount   how much
     */
    public record Installment(int number, LocalDate dueDate, BigDecimal amount) {
    }

    /**
     * Builds the schedule for a component.
     *
     * @param annualAmount the component's {@code amount} — an annual total
     * @param frequency    how it is split
     * @param startDate    the fee plan's start date; the first installment falls here
     */
    public static List<Installment> generate(BigDecimal annualAmount,
                                             FeeFrequency frequency,
                                             LocalDate startDate) {
        if (annualAmount == null || frequency == null || startDate == null) {
            return List.of();
        }

        int count = frequency.installmentCount();
        int monthStep = frequency.monthsBetweenInstallments();

        // Matches the source: plain division, each installment identical, any
        // rounding shortfall left unallocated. See the class javadoc.
        BigDecimal each = annualAmount.divide(
                BigDecimal.valueOf(count), MONEY_SCALE, RoundingMode.HALF_UP);

        List<Installment> schedule = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            schedule.add(new Installment(i + 1, startDate.plusMonths((long) i * monthStep), each));
        }
        return schedule;
    }

    /**
     * The corrected schedule, where the rounding remainder lands on the final
     * installment so the parts sum exactly to the total.
     *
     * <p><b>Not used.</b> Provided so the A9 fix is available without re-deriving
     * it; switching {@link #generate} to call this changes what every existing
     * plan bills, so it needs an explicit decision.
     */
    public static List<Installment> withRemainderOnLast(BigDecimal annualAmount,
                                                        FeeFrequency frequency,
                                                        LocalDate startDate) {
        if (annualAmount == null || frequency == null || startDate == null) {
            return List.of();
        }

        int count = frequency.installmentCount();
        int monthStep = frequency.monthsBetweenInstallments();

        BigDecimal total = annualAmount.setScale(MONEY_SCALE, RoundingMode.HALF_UP);
        BigDecimal each = total.divide(BigDecimal.valueOf(count), MONEY_SCALE, RoundingMode.DOWN);
        BigDecimal remainder = total.subtract(each.multiply(BigDecimal.valueOf(count)));

        List<Installment> schedule = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            BigDecimal amount = (i == count - 1) ? each.add(remainder) : each;
            schedule.add(new Installment(i + 1, startDate.plusMonths((long) i * monthStep), amount));
        }
        return schedule;
    }

    /** Sum of a schedule — used by tests and reconciliation reporting. */
    public static BigDecimal total(List<Installment> schedule) {
        return schedule.stream()
                .map(Installment::amount)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(MONEY_SCALE, RoundingMode.HALF_UP);
    }
}
