package com.schoolsaavy.assessment.domain;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

import java.util.Arrays;
import java.util.Optional;

/**
 * {@code assessment_results.result_status} —
 * {@code ENUM('pass','fail','absent','exempted')}.
 */
public enum ResultStatus {

    PASS("pass"),
    FAIL("fail"),
    ABSENT("absent"),
    EXEMPTED("exempted");

    private final String value;

    ResultStatus(String value) {
        this.value = value;
    }

    @JsonValue
    public String getValue() {
        return value;
    }

    @JsonCreator
    public static ResultStatus fromValue(String value) {
        return parse(value).orElseThrow(() ->
                new IllegalArgumentException("Unknown result status: " + value));
    }

    public static Optional<ResultStatus> parse(String value) {
        if (value == null) {
            return Optional.empty();
        }
        return Arrays.stream(values())
                .filter(s -> s.value.equalsIgnoreCase(value))
                .findFirst();
    }

    /**
     * Whether this result contributes to averages.
     *
     * <p>{@code absent} and {@code exempted} are excluded — a student who did not
     * sit the paper should not drag the class average down with a zero.
     */
    public boolean countsTowardAverage() {
        return this == PASS || this == FAIL;
    }

    @Converter
    public static class ResultStatusConverter implements AttributeConverter<ResultStatus, String> {
        @Override
        public String convertToDatabaseColumn(ResultStatus attribute) {
            return attribute == null ? null : attribute.getValue();
        }

        @Override
        public ResultStatus convertToEntityAttribute(String dbData) {
            return parse(dbData).orElse(null);
        }
    }
}
