package com.schoolsaavy.communication.domain;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import com.schoolsaavy.common.exception.ApiExceptions;

import java.util.Arrays;

/**
 * {@code events.recurrence_type} — {@code ENUM('daily','weekly','monthly','yearly')},
 * nullable.
 *
 * <p>A recurring event is expanded eagerly at creation into one real row per
 * occurrence, by {@code Event::generateRecurringEvents()}. There is no virtual
 * occurrence concept — every date in the series is its own persisted event, and
 * each copy keeps {@code is_recurring = true}.
 *
 * <p><b>The expansion is unbounded (A30).</b> {@code recurrence_end_date} is
 * validated only as {@code after:event_date}, so a daily event ending ten years
 * out inserts ~3,650 rows inside a single request. Preserved, but see
 * {@code EventService} for the guard rail added around it.
 */
public enum RecurrenceType {

    DAILY("daily"),
    WEEKLY("weekly"),
    MONTHLY("monthly"),
    YEARLY("yearly");

    private final String value;

    RecurrenceType(String value) {
        this.value = value;
    }

    @JsonValue
    public String getValue() {
        return value;
    }

    @JsonCreator
    public static RecurrenceType fromValue(String value) {
        if (value == null) {
            return null;
        }
        return Arrays.stream(values())
                .filter(t -> t.value.equalsIgnoreCase(value))
                .findFirst()
                .orElseThrow(() -> ApiExceptions.Validation.of(
                        "recurrence_type", "The selected recurrence type is invalid."));
    }

    /**
     * Persists {@code getValue()} rather than {@code name()}.
     *
     * <p>{@code @Enumerated(EnumType.STRING)} would store the Java constant name,
     * which is not what the column holds — see {@code EnumConverters} for why every
     * enum column in this schema needs one of these.
     */
    @Converter
    public static class RecurrenceTypeConverter implements AttributeConverter<RecurrenceType, String> {

        @Override
        public String convertToDatabaseColumn(RecurrenceType attribute) {
            return attribute == null ? null : attribute.getValue();
        }

        @Override
        public RecurrenceType convertToEntityAttribute(String dbData) {
            // Null stays null: fromValue() substitutes a default for absent input,
            // which is right for request parsing and wrong for a nullable column.
            return dbData == null ? null : fromValue(dbData);
        }
    }
}
