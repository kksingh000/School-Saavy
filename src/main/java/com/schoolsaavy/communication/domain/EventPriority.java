package com.schoolsaavy.communication.domain;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import com.schoolsaavy.common.exception.ApiExceptions;

import java.util.Arrays;

/**
 * {@code events.priority} — {@code ENUM('low','medium','high','urgent')}.
 *
 * <p>Deliberately <b>not</b> {@link NotificationPriority}. The two columns look
 * alike but differ in their middle value: events use {@code medium}, notifications
 * use {@code normal}. Sharing one enum would write {@code normal} into a column
 * whose ENUM does not permit it — MySQL would coerce that to the empty string in
 * non-strict mode, or reject the write in strict mode.
 */
public enum EventPriority {

    LOW("low"),
    MEDIUM("medium"),
    HIGH("high"),
    URGENT("urgent");

    private final String value;

    EventPriority(String value) {
        this.value = value;
    }

    @JsonValue
    public String getValue() {
        return value;
    }

    @JsonCreator
    public static EventPriority fromValue(String value) {
        if (value == null) {
            return MEDIUM;      // the column default
        }
        return Arrays.stream(values())
                .filter(p -> p.value.equalsIgnoreCase(value))
                .findFirst()
                .orElseThrow(() -> ApiExceptions.Validation.of(
                        "priority", "The selected priority is invalid."));
    }

    /**
     * Persists {@code getValue()} rather than {@code name()}.
     *
     * <p>{@code @Enumerated(EnumType.STRING)} would store the Java constant name,
     * which is not what the column holds — see {@code EnumConverters} for why every
     * enum column in this schema needs one of these.
     */
    @Converter
    public static class EventPriorityConverter implements AttributeConverter<EventPriority, String> {

        @Override
        public String convertToDatabaseColumn(EventPriority attribute) {
            return attribute == null ? null : attribute.getValue();
        }

        @Override
        public EventPriority convertToEntityAttribute(String dbData) {
            // Null stays null: fromValue() substitutes a default for absent input,
            // which is right for request parsing and wrong for a nullable column.
            return dbData == null ? null : fromValue(dbData);
        }
    }
}
