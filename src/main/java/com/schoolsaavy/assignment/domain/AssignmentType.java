package com.schoolsaavy.assignment.domain;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;

/** {@code assignments.type} — {@code ENUM('homework','project','quiz','classwork','assessment')}. */
public enum AssignmentType {

    HOMEWORK("homework"),
    PROJECT("project"),
    QUIZ("quiz"),
    CLASSWORK("classwork"),
    ASSESSMENT("assessment");

    /** Types the source intends to require a numeric mark. */
    private static final Set<AssignmentType> REQUIRE_MARKS = EnumSet.of(QUIZ, ASSESSMENT, PROJECT);

    /** Types the source intends to allow feedback-only grading. */
    private static final Set<AssignmentType> ALLOW_FEEDBACK_ONLY = EnumSet.of(HOMEWORK, CLASSWORK);

    private final String value;

    AssignmentType(String value) {
        this.value = value;
    }

    @JsonValue
    public String getValue() {
        return value;
    }

    @JsonCreator
    public static AssignmentType fromValue(String value) {
        return parse(value).orElseThrow(() ->
                new IllegalArgumentException("Unknown assignment type: " + value));
    }

    public static Optional<AssignmentType> parse(String value) {
        if (value == null) {
            return Optional.empty();
        }
        return Arrays.stream(values())
                .filter(t -> t.value.equalsIgnoreCase(value))
                .findFirst();
    }

    /**
     * Whether grading this type demands a numeric mark.
     *
     * <p><b>Deviation (A25 / D-031).</b> The source reads:
     * <pre>
     * in_array($this->type, ['quiz','assessment','project']) || !is_null($this->max_marks)
     * </pre>
     * but {@code max_marks} is {@code INT NOT NULL DEFAULT 100} — it is
     * <strong>never null</strong>. The second clause is therefore always true, the
     * method always returns true, and the companion
     * {@code allowsFeedbackOnlyGrading()} (which requires {@code max_marks} to be
     * null) can never return true.
     *
     * <p>The effect today: grading homework with feedback alone is rejected with
     * "This homework assignment requires numerical marks for grading" — an
     * advertised capability that is unreachable.
     *
     * <p>Implemented as the type check alone, which is the evident intent.
     */
    public boolean requiresNumericalMarks() {
        return REQUIRE_MARKS.contains(this);
    }

    /** Whether this type may be graded with feedback and no mark. */
    public boolean allowsFeedbackOnlyGrading() {
        return ALLOW_FEEDBACK_ONLY.contains(this);
    }

    @Converter
    public static class AssignmentTypeConverter implements AttributeConverter<AssignmentType, String> {
        @Override
        public String convertToDatabaseColumn(AssignmentType attribute) {
            return attribute == null ? null : attribute.getValue();
        }

        @Override
        public AssignmentType convertToEntityAttribute(String dbData) {
            return parse(dbData).orElse(null);
        }
    }
}
