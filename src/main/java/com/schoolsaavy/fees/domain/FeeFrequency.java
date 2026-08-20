package com.schoolsaavy.fees.domain;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

import java.util.Arrays;
import java.util.Optional;

/**
 * {@code fee_structure_components.frequency} and
 * {@code master_fee_components.default_frequency} —
 * {@code ENUM('Monthly','Quarterly','Yearly','One-Time')}.
 *
 * <p><b>Values are capitalised</b>, unlike every other enum in this schema.
 * {@code 'Monthly'}, not {@code 'monthly'}.
 *
 * <h2>The component amount is an ANNUAL total</h2>
 * {@link #installmentCount()} is what a component's {@code amount} gets divided
 * by: {@code Monthly} produces 12 installments of {@code amount / 12},
 * {@code Quarterly} 4 of {@code amount / 4}. So a "Monthly" component priced at
 * 12,000 bills 1,000 a month — the field name reads per-period but the value is
 * yearly (D-009).
 *
 * <p>Preserved exactly: reinterpreting it would multiply every school's billed
 * fees by 12 or 4.
 */
public enum FeeFrequency {

    MONTHLY("Monthly", 12),
    QUARTERLY("Quarterly", 4),
    YEARLY("Yearly", 1),

    /**
     * Added by migrations {@code 2025_09_09_220706} / {@code 220754}.
     *
     * <p>The source's generator switches on the first three only, with no
     * {@code One-Time} branch and no default — so such a component silently
     * produces <strong>zero</strong> installments and is never billed (A8).
     * Treated here as a single installment, identical to {@code Yearly} (D-008).
     */
    ONE_TIME("One-Time", 1);

    private final String value;
    private final int installmentCount;

    FeeFrequency(String value, int installmentCount) {
        this.value = value;
        this.installmentCount = installmentCount;
    }

    @JsonValue
    public String getValue() {
        return value;
    }

    /** How many installments the annual amount is split across. */
    public int installmentCount() {
        return installmentCount;
    }

    /** Months between consecutive installments. Irrelevant when there is only one. */
    public int monthsBetweenInstallments() {
        return switch (this) {
            case MONTHLY -> 1;
            case QUARTERLY -> 3;
            case YEARLY, ONE_TIME -> 12;
        };
    }

    @JsonCreator
    public static FeeFrequency fromValue(String value) {
        return parse(value).orElseThrow(() ->
                new IllegalArgumentException("Unknown fee frequency: " + value));
    }

    public static Optional<FeeFrequency> parse(String value) {
        if (value == null) {
            return Optional.empty();
        }
        return Arrays.stream(values())
                .filter(f -> f.value.equalsIgnoreCase(value))
                .findFirst();
    }

    @Converter
    public static class FeeFrequencyConverter implements AttributeConverter<FeeFrequency, String> {
        @Override
        public String convertToDatabaseColumn(FeeFrequency attribute) {
            return attribute == null ? null : attribute.getValue();
        }

        @Override
        public FeeFrequency convertToEntityAttribute(String dbData) {
            return parse(dbData).orElse(null);
        }
    }
}
