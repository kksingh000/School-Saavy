package com.schoolsaavy.communication.domain;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import com.schoolsaavy.common.exception.ApiExceptions;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

/** {@code notifications.priority} — {@code ENUM('low','normal','high','urgent')}. */
public enum NotificationPriority {

    LOW("low", "Low"),
    NORMAL("normal", "Normal"),
    HIGH("high", "High"),
    URGENT("urgent", "Urgent");

    private final String value;
    private final String label;

    NotificationPriority(String value, String label) {
        this.value = value;
        this.label = label;
    }

    public String getLabel() {
        return label;
    }

    /**
     * The {@code {value: label}} map returned by
     * {@code GET notifications/config/priorities}.
     *
     * <p>Insertion-ordered so the client dropdown stays in severity order.
     */
    public static Map<String, String> asConfigMap() {
        Map<String, String> config = new LinkedHashMap<>();
        for (NotificationPriority priority : values()) {
            config.put(priority.value, priority.label);
        }
        return config;
    }

    @JsonValue
    public String getValue() {
        return value;
    }

    /**
     * Parses a stored or supplied priority.
     *
     * <p><b>A61:</b> {@code SendLateNotificationJob} writes {@code "medium"}, which
     * is not in the column's ENUM ({@code low|normal|high|urgent}). MySQL coerces it
     * to the empty string in non-strict mode and rejects the write in strict mode —
     * either way the late-arrival notification's priority is broken in the source.
     *
     * <p>Mapped to {@code normal}, which is plainly what {@code medium} meant,
     * rather than failing the notification outright. Anything else unrecognised is
     * still rejected.
     */
    @JsonCreator
    public static NotificationPriority fromValue(String value) {
        if (value == null) {
            return NORMAL;      // the column default
        }
        if ("medium".equalsIgnoreCase(value)) {
            return NORMAL;
        }
        return Arrays.stream(values())
                .filter(p -> p.value.equalsIgnoreCase(value))
                .findFirst()
                .orElseThrow(() -> ApiExceptions.Validation.of(
                        "priority", "The selected priority is invalid."));
    }

    /**
     * Whether this priority bypasses a device's quiet hours.
     *
     * <p>Mirrors the source's {@code is_urgent} flag, which is set independently
     * of {@code priority} — the two can disagree, and the source honours whichever
     * the caller set.
     */
    public boolean isHighPriorityDelivery() {
        return this == HIGH || this == URGENT;
    }

    /**
     * Persists {@code getValue()} rather than {@code name()}.
     *
     * <p>{@code @Enumerated(EnumType.STRING)} would store the Java constant name,
     * which is not what the column holds — see {@code EnumConverters} for why every
     * enum column in this schema needs one of these.
     */
    @Converter
    public static class NotificationPriorityConverter implements AttributeConverter<NotificationPriority, String> {

        @Override
        public String convertToDatabaseColumn(NotificationPriority attribute) {
            return attribute == null ? null : attribute.getValue();
        }

        @Override
        public NotificationPriority convertToEntityAttribute(String dbData) {
            // Null stays null: fromValue() substitutes a default for absent input,
            // which is right for request parsing and wrong for a nullable column.
            return dbData == null ? null : fromValue(dbData);
        }
    }
}
