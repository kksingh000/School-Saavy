package com.schoolsaavy.communication.domain;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import com.schoolsaavy.common.exception.ApiExceptions;

import java.util.Arrays;

/**
 * {@code contact_submissions.user_role} —
 * {@code ENUM('Teacher','Principal','Administrator','IT Manager','Other')}.
 *
 * <p>Stored capitalised and with a space in {@code 'IT Manager'}, so the values
 * are carried verbatim rather than derived from the constant names.
 *
 * <p>Unrelated to the application's own {@code Roles} — this is what a prospect
 * ticked on a public marketing form, not an authorisation subject.
 */
public enum ContactUserRole {

    TEACHER("Teacher"),
    PRINCIPAL("Principal"),
    ADMINISTRATOR("Administrator"),
    IT_MANAGER("IT Manager"),
    OTHER("Other");

    private final String value;

    ContactUserRole(String value) {
        this.value = value;
    }

    @JsonValue
    public String getValue() {
        return value;
    }

    @JsonCreator
    public static ContactUserRole fromValue(String value) {
        return Arrays.stream(values())
                .filter(r -> r.value.equalsIgnoreCase(value))
                .findFirst()
                .orElseThrow(() -> ApiExceptions.Validation.of(
                        "user_role", "The selected user role is invalid."));
    }

    /**
     * Persists {@code getValue()} rather than {@code name()}.
     *
     * <p>{@code @Enumerated(EnumType.STRING)} would store the Java constant name,
     * which is not what the column holds — see {@code EnumConverters} for why every
     * enum column in this schema needs one of these.
     */
    @Converter
    public static class ContactUserRoleConverter implements AttributeConverter<ContactUserRole, String> {

        @Override
        public String convertToDatabaseColumn(ContactUserRole attribute) {
            return attribute == null ? null : attribute.getValue();
        }

        @Override
        public ContactUserRole convertToEntityAttribute(String dbData) {
            // Null stays null: fromValue() substitutes a default for absent input,
            // which is right for request parsing and wrong for a nullable column.
            return dbData == null ? null : fromValue(dbData);
        }
    }
}
