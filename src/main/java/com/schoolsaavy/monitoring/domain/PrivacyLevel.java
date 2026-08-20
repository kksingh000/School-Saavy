package com.schoolsaavy.monitoring.domain;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import com.schoolsaavy.common.exception.ApiExceptions;

import java.util.Arrays;

/**
 * {@code school_cameras.privacy_level} — who may watch a camera.
 *
 * <p>Distinct from {@link CameraStatus}, which is about whether the device is up.
 * A camera can be {@code active} and {@code disabled}: streaming fine, but nobody
 * is allowed to watch.
 *
 * <p>The default is {@code restricted}, so a camera added without an explicit
 * privacy level requires per-parent permission rather than being open. That is the
 * right default for a camera pointed at children, and it is preserved.
 */
public enum PrivacyLevel {

    /** Any authenticated parent of the school may watch. */
    PUBLIC("public"),

    /** Requires an approved {@code camera_permissions} row. The column default. */
    RESTRICTED("restricted"),

    /** Staff only; parents are never granted access. */
    PRIVATE("private"),

    /** Nobody may watch, whatever permissions exist. */
    DISABLED("disabled");

    private final String value;

    PrivacyLevel(String value) {
        this.value = value;
    }

    @JsonValue
    public String getValue() {
        return value;
    }

    @JsonCreator
    public static PrivacyLevel fromValue(String value) {
        if (value == null) {
            return RESTRICTED;
        }
        return Arrays.stream(values())
                .filter(v -> v.value.equalsIgnoreCase(value))
                .findFirst()
                .orElseThrow(() -> ApiExceptions.Validation.of(
                        "privacy_level", "The selected privacy level is invalid."));
    }

    /** Whether a parent can ever be granted access at this level. */
    public boolean allowsParentAccess() {
        return this == PUBLIC || this == RESTRICTED;
    }

    /** Whether watching requires an approved permission row. */
    public boolean requiresPermission() {
        return this == RESTRICTED;
    }

    /**
     * Persists {@code getValue()} rather than {@code name()}.
     *
     * <p>{@code @Enumerated(EnumType.STRING)} would store the Java constant name,
     * which is not what the column holds — see {@code EnumConverters} for why every
     * enum column in this schema needs one of these.
     */
    @Converter
    public static class PrivacyLevelConverter implements AttributeConverter<PrivacyLevel, String> {

        @Override
        public String convertToDatabaseColumn(PrivacyLevel attribute) {
            return attribute == null ? null : attribute.getValue();
        }

        @Override
        public PrivacyLevel convertToEntityAttribute(String dbData) {
            // Null stays null: fromValue() substitutes a default for absent input,
            // which is right for request parsing and wrong for a nullable column.
            return dbData == null ? null : fromValue(dbData);
        }
    }
}
