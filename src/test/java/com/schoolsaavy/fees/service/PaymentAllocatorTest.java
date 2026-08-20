package com.schoolsaavy.fees.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pins how a payment is spread across outstanding installments.
 *
 * <p>This is money arithmetic, so the assertions are exact — no tolerance, no
 * approximate comparisons.
 */
class PaymentAllocatorTest {

    private static PaymentAllocator.Outstanding due(long id, String amount, String paid) {
        return new PaymentAllocator.Outstanding(id, new BigDecimal(amount), new BigDecimal(paid));
    }

    @Nested
    @DisplayName("Oldest-first spreading")
    class Spreading {

        @Test
        @DisplayName("a payment covering several installments settles them in order")
        void coversMultiple() {
            var result = PaymentAllocator.allocate(new BigDecimal("2500"), List.of(
                    due(1, "1000", "0"),
                    due(2, "1000", "0"),
                    due(3, "1000", "0")));

            assertThat(result.allocations()).hasSize(3);
            assertThat(result.allocations().get(0).amount()).isEqualByComparingTo("1000.00");
            assertThat(result.allocations().get(1).amount()).isEqualByComparingTo("1000.00");
            assertThat(result.allocations().get(2).amount()).isEqualByComparingTo("500.00");

            assertThat(result.allocations().get(0).fullyPaid()).isTrue();
            assertThat(result.allocations().get(1).fullyPaid()).isTrue();
            assertThat(result.allocations().get(2).fullyPaid())
                    .as("a partial credit must not mark the installment paid")
                    .isFalse();

            assertThat(result.unallocated()).isEqualByComparingTo("0.00");
        }

        @Test
        @DisplayName("a partial payment credits only the first installment")
        void partialPayment() {
            var result = PaymentAllocator.allocate(new BigDecimal("400"), List.of(
                    due(1, "1000", "0"),
                    due(2, "1000", "0")));

            assertThat(result.allocations()).singleElement().satisfies(a -> {
                assertThat(a.installmentId()).isEqualTo(1L);
                assertThat(a.amount()).isEqualByComparingTo("400.00");
                assertThat(a.fullyPaid()).isFalse();
            });
        }

        @Test
        @DisplayName("credits the remaining balance, not the full amount, on part-paid installments")
        void respectsExistingPayments() {
            // 1000 owed, 600 already paid -> only 400 outstanding.
            var result = PaymentAllocator.allocate(new BigDecimal("400"), List.of(
                    due(1, "1000", "600")));

            assertThat(result.allocations()).singleElement().satisfies(a -> {
                assertThat(a.amount()).isEqualByComparingTo("400.00");
                assertThat(a.fullyPaid()).isTrue();
            });
            assertThat(result.unallocated()).isEqualByComparingTo("0.00");
        }

        @Test
        @DisplayName("skips installments that are already settled")
        void skipsSettled() {
            var result = PaymentAllocator.allocate(new BigDecimal("500"), List.of(
                    due(1, "1000", "1000"),   // settled
                    due(2, "1000", "0")));

            assertThat(result.allocations()).singleElement()
                    .satisfies(a -> assertThat(a.installmentId()).isEqualTo(2L));
        }
    }

    @Nested
    @DisplayName("Surplus and shortfall")
    class Edges {

        @Test
        @DisplayName("a surplus is left unallocated — there is no credit balance")
        void surplusStaysUnallocated() {
            var result = PaymentAllocator.allocate(new BigDecimal("1500"), List.of(
                    due(1, "1000", "0")));

            assertThat(PaymentAllocator.totalAllocated(result)).isEqualByComparingTo("1000.00");
            assertThat(result.unallocated())
                    .as("the schema has no credit-balance concept; the surplus is simply not applied")
                    .isEqualByComparingTo("500.00");
        }

        @Test
        @DisplayName("nothing outstanding means the whole payment is unallocated")
        void nothingOutstanding() {
            var result = PaymentAllocator.allocate(new BigDecimal("1000"), List.of());

            assertThat(result.allocations()).isEmpty();
            assertThat(result.unallocated()).isEqualByComparingTo("1000.00");
        }

        @Test
        @DisplayName("a zero or negative payment allocates nothing")
        void nonPositivePayment() {
            assertThat(PaymentAllocator.allocate(BigDecimal.ZERO,
                    List.of(due(1, "1000", "0"))).allocations()).isEmpty();

            assertThat(PaymentAllocator.allocate(new BigDecimal("-50"),
                    List.of(due(1, "1000", "0"))).allocations()).isEmpty();
        }

        @Test
        @DisplayName("a null payment is handled rather than throwing")
        void nullPayment() {
            var result = PaymentAllocator.allocate(null, List.of(due(1, "1000", "0")));

            assertThat(result.allocations()).isEmpty();
            assertThat(result.unallocated()).isEqualByComparingTo("0.00");
        }

        @Test
        @DisplayName("a historically over-paid installment reports zero due, not a negative")
        void overpaidInstallment() {
            // paid_amount exceeding amount is possible in existing data; treating
            // it as negative due would silently inflate the next allocation.
            var overpaid = due(1, "1000", "1200");

            assertThat(overpaid.due()).isEqualByComparingTo("0.00");
        }
    }

    @Nested
    @DisplayName("Money precision")
    class Precision {

        @Test
        @DisplayName("allocations never exceed the payment, even across many installments")
        void neverOverAllocates() {
            var result = PaymentAllocator.allocate(new BigDecimal("833.33"), List.of(
                    due(1, "833.33", "0"),
                    due(2, "833.33", "0"),
                    due(3, "833.33", "0")));

            assertThat(PaymentAllocator.totalAllocated(result))
                    .isEqualByComparingTo("833.33")
                    .isLessThanOrEqualTo(new BigDecimal("833.33"));
        }

        @Test
        @DisplayName("allocated plus unallocated always equals the payment")
        void conservesTotal() {
            var payment = new BigDecimal("2750.55");
            var result = PaymentAllocator.allocate(payment, List.of(
                    due(1, "1000.00", "0"),
                    due(2, "1000.00", "250.00"),
                    due(3, "500.00", "0")));

            // The invariant that matters: money is neither created nor destroyed.
            assertThat(PaymentAllocator.totalAllocated(result).add(result.unallocated()))
                    .isEqualByComparingTo(payment);
        }

        @Test
        @DisplayName("amounts are scaled to two places")
        void twoPlaces() {
            var result = PaymentAllocator.allocate(new BigDecimal("100"), List.of(
                    due(1, "100", "0")));

            assertThat(result.allocations().get(0).amount().scale()).isEqualTo(2);
            assertThat(result.unallocated().scale()).isEqualTo(2);
        }
    }
}
