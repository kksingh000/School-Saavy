package com.schoolsaavy.assessment.domain;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

import java.util.Arrays;
import java.util.Optional;

/**
 * {@code assessments.status} —
 * {@code ENUM('scheduled','in_progress','completed','results_published','cancelled')}.
 *
 * <p>The first three are advanced automatically by the {@code assessment:update-status}
 * command, which runs every five minutes and moves an assessment through the
 * lifecycle based on its date and time window. {@code results_published} and
 * {@code cancelled} are only ever set explicitly.
 */
public enum AssessmentStatus {

    SCHEDULED("scheduled"),
    IN_PROGRESS("in_progress"),
    COMPLETED("completed"),
    RESULTS_PUBLISHED("results_published"),
    CANCELLED("cancelled");

    private final String value;

    AssessmentStatus(String value) {
        this.value = value;
    }

    @JsonValue
    public String getValue() {
        return value;
    }

    @JsonCreator
    public static AssessmentStatus fromValue(String value) {
        return parse(value).orElseThrow(() ->
                new IllegalArgumentException("Unknown assessment status: " + value));
    }

    public static Optional<AssessmentStatus> parse(String value) {
        if (value == null) {
            return Optional.empty();
        }
        return Arrays.stream(values())
                .filter(s -> s.value.equalsIgnoreCase(value))
                .findFirst();
    }

    /**
     * Whether the scheduler may advance this status.
     *
     * <p>A cancelled assessment must not be resurrected by the clock, and one whose
     * results are published must not be walked back to {@code completed}.
     */
    public boolean isAutoAdvanceable() {
        return this == SCHEDULED || this == IN_PROGRESS;
    }

    /** Results can only be entered once the assessment has actually happened. */
    public boolean acceptsResults() {
        return this == COMPLETED || this == RESULTS_PUBLISHED;
    }

    @Converter
    public static class AssessmentStatusConverter implements AttributeConverter<AssessmentStatus, String> {
        @Override
        public String convertToDatabaseColumn(AssessmentStatus attribute) {
            return attribute == null ? null : attribute.getValue();
        }

        @Override
        public AssessmentStatus convertToEntityAttribute(String dbData) {
            return parse(dbData).orElse(null);
        }
    }
}
