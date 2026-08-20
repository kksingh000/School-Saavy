package com.schoolsaavy.communication.domain;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import com.schoolsaavy.common.exception.ApiExceptions;

import java.util.Arrays;

/**
 * {@code notification_deliveries.status} —
 * {@code ENUM('pending','sent','delivered','failed','read','acknowledged')}.
 *
 * <p>These are not a strict progression: {@code read} and {@code acknowledged}
 * are set by the recipient's app, while {@code sent}/{@code delivered}/
 * {@code failed} come from Firebase. A delivery can go straight from
 * {@code sent} to {@code acknowledged} without passing through {@code read}.
 */
public enum DeliveryStatus {

    PENDING("pending"),
    SENT("sent"),
    DELIVERED("delivered"),
    FAILED("failed"),
    READ("read"),
    ACKNOWLEDGED("acknowledged");

    private final String value;

    DeliveryStatus(String value) {
        this.value = value;
    }

    @JsonValue
    public String getValue() {
        return value;
    }

    @JsonCreator
    public static DeliveryStatus fromValue(String value) {
        if (value == null) {
            return PENDING;
        }
        return Arrays.stream(values())
                .filter(s -> s.value.equalsIgnoreCase(value))
                .findFirst()
                .orElseThrow(() -> ApiExceptions.Validation.of(
                        "status", "The selected status is invalid."));
    }

    /** Whether the recipient has seen it — {@code read} or better. */
    public boolean isSeen() {
        return this == READ || this == ACKNOWLEDGED;
    }

    /** Only a failed delivery is worth retrying. */
    public boolean isRetryable() {
        return this == FAILED;
    }

    /**
     * Persists {@code getValue()} rather than {@code name()}.
     *
     * <p>{@code @Enumerated(EnumType.STRING)} would store the Java constant name,
     * which is not what the column holds — see {@code EnumConverters} for why every
     * enum column in this schema needs one of these.
     */
    @Converter
    public static class DeliveryStatusConverter implements AttributeConverter<DeliveryStatus, String> {

        @Override
        public String convertToDatabaseColumn(DeliveryStatus attribute) {
            return attribute == null ? null : attribute.getValue();
        }

        @Override
        public DeliveryStatus convertToEntityAttribute(String dbData) {
            // Null stays null: fromValue() substitutes a default for absent input,
            // which is right for request parsing and wrong for a nullable column.
            return dbData == null ? null : fromValue(dbData);
        }
    }
}
