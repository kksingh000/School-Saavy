package com.schoolsaavy.fees.service;

import com.schoolsaavy.fees.domain.FeeFrequency;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pins the fee installment arithmetic.
 *
 * <p>This is the calculation that decides what every family is billed, so the
 * assertions are literal — including the ones that encode known imperfections.
 */
class InstallmentScheduleTest {

    private static final LocalDate APRIL = LocalDate.of(2026, 4, 1);

    @Nested
    @DisplayName("The amount is an ANNUAL total (D-009)")
    class AnnualTotal {

        @ParameterizedTest(name = "{0} splits 12000 into {1} x {2}")
        @CsvSource({
                "MONTHLY,   12, 1000.00",
                "QUARTERLY,  4, 3000.00",
                "YEARLY,     1, 12000.00",
                "ONE_TIME,   1, 12000.00",
        })
        void dividesAnnualAmount(FeeFrequency frequency, int count, String each) {
            var schedule = InstallmentSchedule.generate(
                    new BigDecimal("12000"), frequency, APRIL);

            assertThat(schedule).hasSize(count);
            assertThat(schedule).allSatisfy(i ->
                    assertThat(i.amount()).isEqualByComparingTo(new BigDecimal(each)));
        }

        @Test
        @DisplayName("a 'Monthly' component priced 12000 bills 1000 a month, not 12000")
        void monthlyIsNotPerMonth() {
            // The field name reads per-period but the stored value is yearly.
            // Reinterpreting it would multiply every school's fees by 12.
            var schedule = InstallmentSchedule.generate(
                    new BigDecimal("12000"), FeeFrequency.MONTHLY, APRIL);

            assertThat(schedule.get(0).amount()).isEqualByComparingTo(new BigDecimal("1000.00"));
            assertThat(InstallmentSchedule.total(schedule))
                    .isEqualByComparingTo(new BigDecimal("12000.00"));
        }
    }

    @Nested
    @DisplayName("Due dates")
    class DueDates {

        @Test
        @DisplayName("monthly installments fall one month apart from the plan start")
        void monthlySpacing() {
            var schedule = InstallmentSchedule.generate(
                    new BigDecimal("1200"), FeeFrequency.MONTHLY, APRIL);

            assertThat(schedule.get(0).dueDate()).isEqualTo(LocalDate.of(2026, 4, 1));
            assertThat(schedule.get(1).dueDate()).isEqualTo(LocalDate.of(2026, 5, 1));
            assertThat(schedule.get(11).dueDate()).isEqualTo(LocalDate.of(2027, 3, 1));
        }

        @Test
        @DisplayName("quarterly installments fall three months apart")
        void quarterlySpacing() {
            var schedule = InstallmentSchedule.generate(
                    new BigDecimal("1200"), FeeFrequency.QUARTERLY, APRIL);

            assertThat(schedule).extracting(InstallmentSchedule.Installment::dueDate)
                    .containsExactly(
                            LocalDate.of(2026, 4, 1),
                            LocalDate.of(2026, 7, 1),
                            LocalDate.of(2026, 10, 1),
                            LocalDate.of(2027, 1, 1));
        }

        @Test
        @DisplayName("a single installment falls on the plan start date")
        void singleInstallment() {
            var yearly = InstallmentSchedule.generate(
                    new BigDecimal("1200"), FeeFrequency.YEARLY, APRIL);

            assertThat(yearly).singleElement()
                    .satisfies(i -> assertThat(i.dueDate()).isEqualTo(APRIL));
        }

        @Test
        @DisplayName("month-end start dates clamp rather than overflow")
        void monthEndClamping() {
            // 31 Jan + 1 month is 28 Feb, not 3 March — java.time clamps, and so
            // does Carbon's addMonths(), so the two agree.
            var schedule = InstallmentSchedule.generate(
                    new BigDecimal("1200"), FeeFrequency.MONTHLY, LocalDate.of(2026, 1, 31));

            assertThat(schedule.get(1).dueDate()).isEqualTo(LocalDate.of(2026, 2, 28));
            assertThat(schedule.get(2).dueDate()).isEqualTo(LocalDate.of(2026, 3, 31));
        }
    }

    @Nested
    @DisplayName("One-Time is billed, not silently dropped (D-008)")
    class OneTime {

        @Test
        @DisplayName("generates a single installment for the full amount")
        void generatesOne() {
            // The source's switch has no One-Time branch and no default, so such a
            // component produces ZERO installments and is never billed (A8).
            var schedule = InstallmentSchedule.generate(
                    new BigDecimal("5000"), FeeFrequency.ONE_TIME, APRIL);

            assertThat(schedule).singleElement().satisfies(i -> {
                assertThat(i.number()).isEqualTo(1);
                assertThat(i.dueDate()).isEqualTo(APRIL);
                assertThat(i.amount()).isEqualByComparingTo(new BigDecimal("5000.00"));
            });
        }

        @ParameterizedTest(name = "{0} produces at least one installment")
        @EnumSource(FeeFrequency.class)
        @DisplayName("every frequency bills something — none is silently skipped")
        void noFrequencyIsSkipped(FeeFrequency frequency) {
            assertThat(InstallmentSchedule.generate(new BigDecimal("1200"), frequency, APRIL))
                    .as("a component that generates no installments is never billed")
                    .isNotEmpty();
        }
    }

    @Nested
    @DisplayName("Rounding — the preserved shortfall (A9)")
    class Rounding {

        @Test
        @DisplayName("12 x (10000/12) sums to 9999.96, four paise short — preserved")
        void knownShortfall() {
            var schedule = InstallmentSchedule.generate(
                    new BigDecimal("10000"), FeeFrequency.MONTHLY, APRIL);

            assertThat(schedule.get(0).amount()).isEqualByComparingTo(new BigDecimal("833.33"));

            // Deliberately asserting the DISCREPANCY. Fixing it would change what
            // existing plans bill and stop historical totals reconciling.
            assertThat(InstallmentSchedule.total(schedule))
                    .isEqualByComparingTo(new BigDecimal("9999.96"))
                    .isNotEqualByComparingTo(new BigDecimal("10000.00"));
        }

        @Test
        @DisplayName("amounts that divide evenly have no shortfall")
        void evenDivisionIsExact() {
            var schedule = InstallmentSchedule.generate(
                    new BigDecimal("12000"), FeeFrequency.MONTHLY, APRIL);

            assertThat(InstallmentSchedule.total(schedule))
                    .isEqualByComparingTo(new BigDecimal("12000.00"));
        }

        @Test
        @DisplayName("the available fix sums exactly, putting the remainder on the last installment")
        void correctedVariantReconciles() {
            var fixed = InstallmentSchedule.withRemainderOnLast(
                    new BigDecimal("10000"), FeeFrequency.MONTHLY, APRIL);

            assertThat(fixed.get(0).amount()).isEqualByComparingTo(new BigDecimal("833.33"));
            assertThat(fixed.get(11).amount()).isEqualByComparingTo(new BigDecimal("833.37"));
            assertThat(InstallmentSchedule.total(fixed))
                    .isEqualByComparingTo(new BigDecimal("10000.00"));
        }
    }

    @Nested
    @DisplayName("Edge cases")
    class Edges {

        @Test
        @DisplayName("a zero amount still schedules installments, each zero")
        void zeroAmount() {
            var schedule = InstallmentSchedule.generate(
                    BigDecimal.ZERO, FeeFrequency.MONTHLY, APRIL);

            assertThat(schedule).hasSize(12);
            assertThat(InstallmentSchedule.total(schedule)).isEqualByComparingTo(BigDecimal.ZERO);
        }

        @Test
        @DisplayName("null inputs yield an empty schedule rather than throwing")
        void nullsAreEmpty() {
            assertThat(InstallmentSchedule.generate(null, FeeFrequency.MONTHLY, APRIL)).isEmpty();
            assertThat(InstallmentSchedule.generate(BigDecimal.TEN, null, APRIL)).isEmpty();
            assertThat(InstallmentSchedule.generate(BigDecimal.TEN, FeeFrequency.MONTHLY, null)).isEmpty();
        }

        @Test
        @DisplayName("installment numbers are 1-based and sequential")
        void numbering() {
            var schedule = InstallmentSchedule.generate(
                    new BigDecimal("1200"), FeeFrequency.QUARTERLY, APRIL);

            assertThat(schedule).extracting(InstallmentSchedule.Installment::number)
                    .containsExactly(1, 2, 3, 4);
        }
    }

    @Nested
    @DisplayName("Enum wire values")
    class WireValues {

        @Test
        @DisplayName("fee frequencies are Capitalised, unlike every other enum here")
        void capitalised() {
            assertThat(FeeFrequency.MONTHLY.getValue()).isEqualTo("Monthly");
            assertThat(FeeFrequency.ONE_TIME.getValue()).isEqualTo("One-Time");
        }

        @Test
        @DisplayName("parsing is case-insensitive, so stored casing drift still loads")
        void tolerantParsing() {
            assertThat(FeeFrequency.parse("monthly")).contains(FeeFrequency.MONTHLY);
            assertThat(FeeFrequency.parse("ONE-TIME")).contains(FeeFrequency.ONE_TIME);
            assertThat(FeeFrequency.parse("weekly")).isEmpty();
        }
    }
}
