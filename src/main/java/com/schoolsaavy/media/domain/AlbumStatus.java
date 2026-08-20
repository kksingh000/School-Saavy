package com.schoolsaavy.media.domain;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import com.schoolsaavy.common.exception.ApiExceptions;

import java.util.Arrays;

/** {@code gallery_albums.status} — {@code ENUM('active','inactive','archived')}. */
public enum AlbumStatus {

    ACTIVE("active"),
    INACTIVE("inactive"),
    ARCHIVED("archived");

    private final String value;

    AlbumStatus(String value) {
        this.value = value;
    }

    @JsonValue
    public String getValue() {
        return value;
    }

    @JsonCreator
    public static AlbumStatus fromValue(String value) {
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
    public static class AlbumStatusConverter implements AttributeConverter<AlbumStatus, String> {

        @Override
        public String convertToDatabaseColumn(AlbumStatus attribute) {
            return attribute == null ? null : attribute.getValue();
        }

        @Override
        public AlbumStatus convertToEntityAttribute(String dbData) {
            // Null stays null: fromValue() substitutes a default for absent input,
            // which is right for request parsing and wrong for a nullable column.
            return dbData == null ? null : fromValue(dbData);
        }
    }
}
