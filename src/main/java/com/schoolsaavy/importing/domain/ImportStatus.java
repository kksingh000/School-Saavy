package com.schoolsaavy.importing.domain;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import com.schoolsaavy.common.exception.ApiExceptions;

import java.util.Arrays;

/**
 * {@code student_imports.status} —
 * {@code ENUM('pending','processing','completed','failed','cancelled')}.
 *
 * <p>{@code completed} means the run finished, not that every row succeeded — a
 * file where half the rows were rejected still completes. {@code failed} is
 * reserved for the run itself breaking, e.g. an unreadable file.
 */
public enum ImportStatus {

    PENDING("pending"),
    PROCESSING("processing"),
    COMPLETED("completed"),
    FAILED("failed"),
    CANCELLED("cancelled");

    private final String value;

    ImportStatus(String value) {
        this.value = value;
    }

    @JsonValue
    public String getValue() {
        return value;
    }

    @JsonCreator
    public static ImportStatus fromValue(String value) {
        if (value == null) {
            return PENDING;
        }
        return Arrays.stream(values())
                .filter(v -> v.value.equalsIgnoreCase(value))
                .findFirst()
                .orElseThrow(() -> ApiExceptions.Validation.of(
                        "status", "The selected status is invalid."));
    }

    /** Whether the run has stopped, however it ended. */
    public boolean isTerminal() {
        return this == COMPLETED || this == FAILED || this == CANCELLED;
    }

    /** Only a run that has not started or finished can be cancelled. */
    public boolean isCancellable() {
        return this == PENDING || this == PROCESSING;
    }

    /**
     * Persists {@code getValue()} rather than {@code name()}.
     *
     * <p>{@code @Enumerated(EnumType.STRING)} would store the Java constant name,
     * which is not what the column holds — see {@code EnumConverters} for why every
     * enum column in this schema needs one of these.
     */
    @Converter
    public static class ImportStatusConverter implements AttributeConverter<ImportStatus, String> {

        @Override
        public String convertToDatabaseColumn(ImportStatus attribute) {
            return attribute == null ? null : attribute.getValue();
        }

        @Override
        public ImportStatus convertToEntityAttribute(String dbData) {
            // Null stays null: fromValue() substitutes a default for absent input,
            // which is right for request parsing and wrong for a nullable column.
            return dbData == null ? null : fromValue(dbData);
        }
    }
}
