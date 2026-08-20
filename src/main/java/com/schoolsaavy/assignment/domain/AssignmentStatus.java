package com.schoolsaavy.assignment.domain;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

import java.util.Arrays;
import java.util.Optional;

/** {@code assignments.status} — {@code ENUM('draft','published','completed','graded')}. */
public enum AssignmentStatus {

    DRAFT("draft"),
    PUBLISHED("published"),
    COMPLETED("completed"),
    GRADED("graded");

    private final String value;

    AssignmentStatus(String value) {
        this.value = value;
    }

    @JsonValue
    public String getValue() {
        return value;
    }

    @JsonCreator
    public static AssignmentStatus fromValue(String value) {
        return parse(value).orElseThrow(() ->
                new IllegalArgumentException("Unknown assignment status: " + value));
    }

    public static Optional<AssignmentStatus> parse(String value) {
        if (value == null) {
            return Optional.empty();
        }
        return Arrays.stream(values())
                .filter(s -> s.value.equalsIgnoreCase(value))
                .findFirst();
    }

    /** Drafts are invisible to students and parents. */
    public boolean isVisibleToStudents() {
        return this != DRAFT;
    }

    @Converter
    public static class AssignmentStatusConverter implements AttributeConverter<AssignmentStatus, String> {
        @Override
        public String convertToDatabaseColumn(AssignmentStatus attribute) {
            return attribute == null ? null : attribute.getValue();
        }

        @Override
        public AssignmentStatus convertToEntityAttribute(String dbData) {
            return parse(dbData).orElse(null);
        }
    }
}
