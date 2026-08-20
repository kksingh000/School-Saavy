package com.schoolsaavy.monitoring.domain;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import com.schoolsaavy.common.exception.ApiExceptions;

import java.util.Arrays;

/** {@code camera_schedules.schedule_type}. */
public enum ScheduleType {

    ACTIVE("active"),
    RESTRICTED("restricted"),
    MAINTENANCE("maintenance");

    private final String value;

    ScheduleType(String value) {
        this.value = value;
    }

    @JsonValue
    public String getValue() {
        return value;
    }

    @JsonCreator
    public static ScheduleType fromValue(String value) {
        if (value == null) {
            return ACTIVE;
        }
        return Arrays.stream(values())
                .filter(v -> v.value.equalsIgnoreCase(value))
                .findFirst()
                .orElseThrow(() -> ApiExceptions.Validation.of(
                        "schedule_type", "The selected schedule type is invalid."));
    }

    /**
     * Persists {@code getValue()} rather than {@code name()}.
     *
     * <p>{@code @Enumerated(EnumType.STRING)} would store the Java constant name,
     * which is not what the column holds — see {@code EnumConverters} for why every
     * enum column in this schema needs one of these.
     */
    @Converter
    public static class ScheduleTypeConverter implements AttributeConverter<ScheduleType, String> {

        @Override
        public String convertToDatabaseColumn(ScheduleType attribute) {
            return attribute == null ? null : attribute.getValue();
        }

        @Override
        public ScheduleType convertToEntityAttribute(String dbData) {
            // Null stays null: fromValue() substitutes a default for absent input,
            // which is right for request parsing and wrong for a nullable column.
            return dbData == null ? null : fromValue(dbData);
        }
    }
}
