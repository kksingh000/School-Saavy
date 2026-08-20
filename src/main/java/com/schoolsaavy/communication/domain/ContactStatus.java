package com.schoolsaavy.communication.domain;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import com.schoolsaavy.common.exception.ApiExceptions;

import java.util.Arrays;

/**
 * {@code contact_submissions.status} —
 * {@code ENUM('pending','contacted','demo_scheduled','converted','spam')}.
 *
 * <p>A sales pipeline, not a moderation state: {@code spam} is only ever set by a
 * human in the admin queue. Automatic spam filtering is disabled in the source.
 */
public enum ContactStatus {

    PENDING("pending"),
    CONTACTED("contacted"),
    DEMO_SCHEDULED("demo_scheduled"),
    CONVERTED("converted"),
    SPAM("spam");

    private final String value;

    ContactStatus(String value) {
        this.value = value;
    }

    @JsonValue
    public String getValue() {
        return value;
    }

    @JsonCreator
    public static ContactStatus fromValue(String value) {
        return Arrays.stream(values())
                .filter(s -> s.value.equalsIgnoreCase(value))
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
    public static class ContactStatusConverter implements AttributeConverter<ContactStatus, String> {

        @Override
        public String convertToDatabaseColumn(ContactStatus attribute) {
            return attribute == null ? null : attribute.getValue();
        }

        @Override
        public ContactStatus convertToEntityAttribute(String dbData) {
            // Null stays null: fromValue() substitutes a default for absent input,
            // which is right for request parsing and wrong for a nullable column.
            return dbData == null ? null : fromValue(dbData);
        }
    }
}
