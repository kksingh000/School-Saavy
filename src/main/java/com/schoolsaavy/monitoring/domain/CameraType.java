package com.schoolsaavy.monitoring.domain;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import com.schoolsaavy.common.exception.ApiExceptions;

import java.util.Arrays;

/** {@code school_cameras.camera_type}. */
public enum CameraType {

    CLASSROOM("classroom"),
    PLAYGROUND("playground"),
    LIBRARY("library"),
    CAFETERIA("cafeteria"),
    LABORATORY("laboratory"),
    AUDITORIUM("auditorium"),
    ENTRANCE("entrance"),
    OTHER("other");

    private final String value;

    CameraType(String value) {
        this.value = value;
    }

    @JsonValue
    public String getValue() {
        return value;
    }

    @JsonCreator
    public static CameraType fromValue(String value) {
        // NOT NULL with no column default — a missing value is a validation error,
        // not something to guess a default for.
        return Arrays.stream(values())
                .filter(v -> v.value.equalsIgnoreCase(value))
                .findFirst()
                .orElseThrow(() -> ApiExceptions.Validation.of(
                        "camera_type", "The selected camera type is invalid."));
    }

    /**
     * Persists {@code getValue()} rather than {@code name()}.
     *
     * <p>{@code @Enumerated(EnumType.STRING)} would store the Java constant name,
     * which is not what the column holds — see {@code EnumConverters} for why every
     * enum column in this schema needs one of these.
     */
    @Converter
    public static class CameraTypeConverter implements AttributeConverter<CameraType, String> {

        @Override
        public String convertToDatabaseColumn(CameraType attribute) {
            return attribute == null ? null : attribute.getValue();
        }

        @Override
        public CameraType convertToEntityAttribute(String dbData) {
            // Null stays null: fromValue() substitutes a default for absent input,
            // which is right for request parsing and wrong for a nullable column.
            return dbData == null ? null : fromValue(dbData);
        }
    }
}
