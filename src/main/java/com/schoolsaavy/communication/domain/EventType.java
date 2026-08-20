package com.schoolsaavy.communication.domain;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import com.schoolsaavy.common.exception.ApiExceptions;

import java.util.Arrays;

/**
 * {@code events.type} — {@code ENUM('announcement','holiday','exam','meeting',
 * 'sports','cultural','academic','emergency','other')}.
 */
public enum EventType {

    ANNOUNCEMENT("announcement"),
    HOLIDAY("holiday"),
    EXAM("exam"),
    MEETING("meeting"),
    SPORTS("sports"),
    CULTURAL("cultural"),
    ACADEMIC("academic"),
    EMERGENCY("emergency"),
    OTHER("other");

    private final String value;

    EventType(String value) {
        this.value = value;
    }

    @JsonValue
    public String getValue() {
        return value;
    }

    @JsonCreator
    public static EventType fromValue(String value) {
        return Arrays.stream(values())
                .filter(t -> t.value.equalsIgnoreCase(value))
                .findFirst()
                .orElseThrow(() -> ApiExceptions.Validation.of(
                        "type", "The selected type is invalid."));
    }

    /**
     * Persists {@code getValue()} rather than {@code name()}.
     *
     * <p>{@code @Enumerated(EnumType.STRING)} would store the Java constant name,
     * which is not what the column holds — see {@code EnumConverters} for why every
     * enum column in this schema needs one of these.
     */
    @Converter
    public static class EventTypeConverter implements AttributeConverter<EventType, String> {

        @Override
        public String convertToDatabaseColumn(EventType attribute) {
            return attribute == null ? null : attribute.getValue();
        }

        @Override
        public EventType convertToEntityAttribute(String dbData) {
            // Null stays null: fromValue() substitutes a default for absent input,
            // which is right for request parsing and wrong for a nullable column.
            return dbData == null ? null : fromValue(dbData);
        }
    }
}
