package com.schoolsaavy.fees.domain;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

import java.util.Arrays;
import java.util.Optional;

/**
 * {@code fee_installments.status} — {@code ENUM('Pending','Paid','Overdue')}.
 * Capitalised, like the other fee enums.
 */
public enum InstallmentStatus {

    PENDING("Pending"),
    PAID("Paid"),
    OVERDUE("Overdue");

    private final String value;

    InstallmentStatus(String value) {
        this.value = value;
    }

    @JsonValue
    public String getValue() {
        return value;
    }

    @JsonCreator
    public static InstallmentStatus fromValue(String value) {
        return parse(value).orElseThrow(() ->
                new IllegalArgumentException("Unknown installment status: " + value));
    }

    public static Optional<InstallmentStatus> parse(String value) {
        if (value == null) {
            return Optional.empty();
        }
        return Arrays.stream(values())
                .filter(s -> s.value.equalsIgnoreCase(value))
                .findFirst();
    }

    /** Whether this installment can still receive an allocation. */
    public boolean isOutstanding() {
        return this == PENDING || this == OVERDUE;
    }

    @Converter
    public static class InstallmentStatusConverter implements AttributeConverter<InstallmentStatus, String> {
        @Override
        public String convertToDatabaseColumn(InstallmentStatus attribute) {
            return attribute == null ? null : attribute.getValue();
        }

        @Override
        public InstallmentStatus convertToEntityAttribute(String dbData) {
            return parse(dbData).orElse(null);
        }
    }
}
