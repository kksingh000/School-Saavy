package com.schoolsaavy.fees.domain;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

import java.util.Arrays;
import java.util.Optional;

/**
 * {@code payments.status} — {@code ENUM('Success','Failed','Pending')},
 * defaulting to {@code Success}.
 *
 * <p>Only {@link #SUCCESS} payments are allocated to installments; the allocation
 * job skips anything else.
 */
public enum PaymentStatus {

    SUCCESS("Success"),
    FAILED("Failed"),
    PENDING("Pending");

    private final String value;

    PaymentStatus(String value) {
        this.value = value;
    }

    @JsonValue
    public String getValue() {
        return value;
    }

    @JsonCreator
    public static PaymentStatus fromValue(String value) {
        return parse(value).orElseThrow(() ->
                new IllegalArgumentException("Unknown payment status: " + value));
    }

    public static Optional<PaymentStatus> parse(String value) {
        if (value == null) {
            return Optional.empty();
        }
        return Arrays.stream(values())
                .filter(s -> s.value.equalsIgnoreCase(value))
                .findFirst();
    }

    /** Whether this payment should be allocated against outstanding installments. */
    public boolean isAllocatable() {
        return this == SUCCESS;
    }

    @Converter
    public static class PaymentStatusConverter implements AttributeConverter<PaymentStatus, String> {
        @Override
        public String convertToDatabaseColumn(PaymentStatus attribute) {
            return attribute == null ? null : attribute.getValue();
        }

        @Override
        public PaymentStatus convertToEntityAttribute(String dbData) {
            return parse(dbData).orElse(null);
        }
    }
}
