package com.schoolsaavy.media.domain;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import com.schoolsaavy.common.exception.ApiExceptions;

import java.util.Arrays;

/** {@code gallery_media.status} — {@code ENUM('active','processing','failed','archived')}. {@code processing} is set while a thumbnail is being generated. */
public enum MediaStatus {

    ACTIVE("active"),
    PROCESSING("processing"),
    FAILED("failed"),
    ARCHIVED("archived");

    private final String value;

    MediaStatus(String value) {
        this.value = value;
    }

    @JsonValue
    public String getValue() {
        return value;
    }

    @JsonCreator
    public static MediaStatus fromValue(String value) {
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
    public static class MediaStatusConverter implements AttributeConverter<MediaStatus, String> {

        @Override
        public String convertToDatabaseColumn(MediaStatus attribute) {
            return attribute == null ? null : attribute.getValue();
        }

        @Override
        public MediaStatus convertToEntityAttribute(String dbData) {
            // Null stays null: fromValue() substitutes a default for absent input,
            // which is right for request parsing and wrong for a nullable column.
            return dbData == null ? null : fromValue(dbData);
        }
    }
}
