package com.schoolsaavy.communication.domain;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import com.schoolsaavy.common.exception.ApiExceptions;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * {@code notifications.type}.
 *
 * <p>A {@code VARCHAR}, not an ENUM — the column accepts anything, but the source
 * publishes this fixed list through {@code GET notifications/config/types} and
 * validates against it on send. Modelled as an enum so an unknown type is rejected
 * at the edge rather than written and later failing to render.
 *
 * <p>The label is the display string the config endpoint returns; the order below
 * is the order that endpoint emits, which clients render as-is.
 */
public enum NotificationType {

    GENERAL("general", "General"),
    ASSIGNMENT("assignment", "Assignment"),
    ASSESSMENT("assessment", "Assessment"),
    ATTENDANCE("attendance", "Attendance"),
    EVENT("event", "Event"),
    FEE("fee", "Fee"),
    RESULT("result", "Result"),
    ANNOUNCEMENT("announcement", "Announcement"),

    /**
     * Written by {@code SendEmergencyAlertJob} but absent from
     * {@code Notification::getTypes()}, so it never appears in the config endpoint
     * or the admin dropdown. The column is a VARCHAR, so it stores fine — the list
     * is simply incomplete. Represented here so an emergency alert is not rejected
     * on write; {@link #isPublished()} keeps it out of the dropdown (A61).
     */
    EMERGENCY("emergency", "Emergency");

    private final String value;
    private final String label;

    NotificationType(String value, String label) {
        this.value = value;
        this.label = label;
    }

    /** Whether the type appears in the config endpoint's dropdown. */
    public boolean isPublished() {
        return this != EMERGENCY;
    }

    @JsonValue
    public String getValue() {
        return value;
    }

    public String getLabel() {
        return label;
    }

    @JsonCreator
    public static NotificationType fromValue(String value) {
        if (value == null) {
            return GENERAL;
        }
        return Arrays.stream(values())
                .filter(t -> t.value.equalsIgnoreCase(value))
                .findFirst()
                .orElseThrow(() -> ApiExceptions.Validation.of(
                        "type", "The selected type is invalid."));
    }

    /**
     * The {@code {value: label}} map returned by
     * {@code GET notifications/config/types}.
     *
     * <p>Insertion-ordered: PHP associative arrays serialise in insertion order and
     * clients render the list in the order given, so a {@code HashMap} here would
     * shuffle the dropdown between deployments.
     */
    public static Map<String, String> asConfigMap() {
        Map<String, String> config = new LinkedHashMap<>();
        for (NotificationType type : values()) {
            if (type.isPublished()) {
                config.put(type.value, type.label);
            }
        }
        return config;
    }

    /**
     * Persists {@code getValue()} rather than {@code name()}.
     *
     * <p>{@code @Enumerated(EnumType.STRING)} would store the Java constant name,
     * which is not what the column holds — see {@code EnumConverters} for why every
     * enum column in this schema needs one of these.
     */
    @Converter
    public static class NotificationTypeConverter implements AttributeConverter<NotificationType, String> {

        @Override
        public String convertToDatabaseColumn(NotificationType attribute) {
            return attribute == null ? null : attribute.getValue();
        }

        @Override
        public NotificationType convertToEntityAttribute(String dbData) {
            // Null stays null: fromValue() substitutes a default for absent input,
            // which is right for request parsing and wrong for a nullable column.
            return dbData == null ? null : fromValue(dbData);
        }
    }
}
