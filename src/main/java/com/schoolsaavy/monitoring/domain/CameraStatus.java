package com.schoolsaavy.monitoring.domain;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import com.schoolsaavy.common.exception.ApiExceptions;

import java.util.Arrays;

/** {@code school_cameras.status} — whether the device itself is up. */
public enum CameraStatus {

    ACTIVE("active"),
    INACTIVE("inactive"),
    MAINTENANCE("maintenance"),
    OFFLINE("offline");

    private final String value;

    CameraStatus(String value) {
        this.value = value;
    }

    @JsonValue
    public String getValue() {
        return value;
    }

    @JsonCreator
    public static CameraStatus fromValue(String value) {
        if (value == null) {
            return ACTIVE;
        }
        return Arrays.stream(values())
                .filter(v -> v.value.equalsIgnoreCase(value))
                .findFirst()
                .orElseThrow(() -> ApiExceptions.Validation.of(
                        "status", "The selected status is invalid."));
    }

    /**
     * Persists {@code getValue()} rather than {@code name()}.
     *
     * <p>{@code @Enumerated(EnumType.STRING)} would store the Java constant name,
     * which is not what the column holds — see {@code EnumConverters} for why every
     * enum column in this schema needs one of these.
     */
    @Converter
    public static class CameraStatusConverter implements AttributeConverter<CameraStatus, String> {

        @Override
        public String convertToDatabaseColumn(CameraStatus attribute) {
            return attribute == null ? null : attribute.getValue();
        }

        @Override
        public CameraStatus convertToEntityAttribute(String dbData) {
            // Null stays null: fromValue() substitutes a default for absent input,
            // which is right for request parsing and wrong for a nullable column.
            return dbData == null ? null : fromValue(dbData);
        }
    }
}
