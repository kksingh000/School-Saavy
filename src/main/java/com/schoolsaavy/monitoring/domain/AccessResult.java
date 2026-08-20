package com.schoolsaavy.monitoring.domain;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import com.schoolsaavy.common.exception.ApiExceptions;

import java.util.Arrays;

/** {@code camera_access_logs.access_result}. */
public enum AccessResult {

    SUCCESS("success"),
    DENIED("denied"),
    ERROR("error"),
    TIMEOUT("timeout");

    private final String value;

    AccessResult(String value) {
        this.value = value;
    }

    @JsonValue
    public String getValue() {
        return value;
    }

    @JsonCreator
    public static AccessResult fromValue(String value) {
        if (value == null) {
            return SUCCESS;
        }
        return Arrays.stream(values())
                .filter(v -> v.value.equalsIgnoreCase(value))
                .findFirst()
                .orElseThrow(() -> ApiExceptions.Validation.of(
                        "access_result", "The selected access result is invalid."));
    }

    /**
     * Persists {@code getValue()} rather than {@code name()}.
     *
     * <p>{@code @Enumerated(EnumType.STRING)} would store the Java constant name,
     * which is not what the column holds — see {@code EnumConverters} for why every
     * enum column in this schema needs one of these.
     */
    @Converter
    public static class AccessResultConverter implements AttributeConverter<AccessResult, String> {

        @Override
        public String convertToDatabaseColumn(AccessResult attribute) {
            return attribute == null ? null : attribute.getValue();
        }

        @Override
        public AccessResult convertToEntityAttribute(String dbData) {
            // Null stays null: fromValue() substitutes a default for absent input,
            // which is right for request parsing and wrong for a nullable column.
            return dbData == null ? null : fromValue(dbData);
        }
    }
}
