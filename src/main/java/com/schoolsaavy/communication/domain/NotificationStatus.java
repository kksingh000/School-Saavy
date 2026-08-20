package com.schoolsaavy.communication.domain;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import com.schoolsaavy.common.exception.ApiExceptions;

import java.util.Arrays;

/**
 * {@code notifications.status} —
 * {@code ENUM('draft','scheduled','pending','sending','sent','failed','partial')}.
 *
 * <p>{@code partial} means some recipients received it and some did not; the
 * source sets it when {@code failed_sends > 0 && successful_sends > 0}.
 */
public enum NotificationStatus {

    DRAFT("draft"),
    SCHEDULED("scheduled"),
    PENDING("pending"),
    SENDING("sending"),
    SENT("sent"),
    FAILED("failed"),
    PARTIAL("partial");

    private final String value;

    NotificationStatus(String value) {
        this.value = value;
    }

    @JsonValue
    public String getValue() {
        return value;
    }

    @JsonCreator
    public static NotificationStatus fromValue(String value) {
        if (value == null) {
            return PENDING;     // the column default
        }
        return Arrays.stream(values())
                .filter(s -> s.value.equalsIgnoreCase(value))
                .findFirst()
                .orElseThrow(() -> ApiExceptions.Validation.of(
                        "status", "The selected status is invalid."));
    }

    /** Whether a retry is meaningful — only a wholly or partly failed send. */
    public boolean isRetryable() {
        return this == FAILED || this == PARTIAL;
    }

    /** Whether the scheduler should pick this up when its time arrives. */
    public boolean isAwaitingDispatch() {
        return this == SCHEDULED || this == PENDING;
    }

    /**
     * Persists {@code getValue()} rather than {@code name()}.
     *
     * <p>{@code @Enumerated(EnumType.STRING)} would store the Java constant name,
     * which is not what the column holds — see {@code EnumConverters} for why every
     * enum column in this schema needs one of these.
     */
    @Converter
    public static class NotificationStatusConverter implements AttributeConverter<NotificationStatus, String> {

        @Override
        public String convertToDatabaseColumn(NotificationStatus attribute) {
            return attribute == null ? null : attribute.getValue();
        }

        @Override
        public NotificationStatus convertToEntityAttribute(String dbData) {
            // Null stays null: fromValue() substitutes a default for absent input,
            // which is right for request parsing and wrong for a nullable column.
            return dbData == null ? null : fromValue(dbData);
        }
    }
}
