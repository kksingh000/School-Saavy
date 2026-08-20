package com.schoolsaavy.assignment.domain;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;

/**
 * {@code assignment_submissions.status} —
 * {@code ENUM('pending','submitted','graded','returned')}.
 *
 * <p>{@code returned} means "sent back for revision", not "returned with a grade" —
 * it is a re-work request.
 */
public enum SubmissionStatus {

    PENDING("pending"),
    SUBMITTED("submitted"),
    GRADED("graded"),
    RETURNED("returned");

    /** {@code canBeGraded()} — a submission must be in one of these to be graded. */
    private static final Set<SubmissionStatus> GRADABLE = EnumSet.of(SUBMITTED, RETURNED);

    private final String value;

    SubmissionStatus(String value) {
        this.value = value;
    }

    @JsonValue
    public String getValue() {
        return value;
    }

    @JsonCreator
    public static SubmissionStatus fromValue(String value) {
        return parse(value).orElseThrow(() ->
                new IllegalArgumentException("Unknown submission status: " + value));
    }

    public static Optional<SubmissionStatus> parse(String value) {
        if (value == null) {
            return Optional.empty();
        }
        return Arrays.stream(values())
                .filter(s -> s.value.equalsIgnoreCase(value))
                .findFirst();
    }

    /**
     * Whether a submission in this state can be graded.
     *
     * <p>{@code pending} is excluded — a student who has not submitted cannot be
     * marked — and so is {@code graded}, so re-grading requires sending the work
     * back for revision first.
     */
    public boolean isGradable() {
        return GRADABLE.contains(this);
    }

    @Converter
    public static class SubmissionStatusConverter implements AttributeConverter<SubmissionStatus, String> {
        @Override
        public String convertToDatabaseColumn(SubmissionStatus attribute) {
            return attribute == null ? null : attribute.getValue();
        }

        @Override
        public SubmissionStatus convertToEntityAttribute(String dbData) {
            return parse(dbData).orElse(null);
        }
    }
}
