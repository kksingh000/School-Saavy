package com.schoolsaavy.attendance.domain;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

import java.util.Arrays;
import java.util.Optional;

/**
 * {@code attendances.status} — {@code ENUM('present','absent','late','excused','leave')}.
 *
 * <p>{@code leave} was appended by migration {@code 2025_08_03_131626}; the other
 * four are original.
 *
 * <p>Only {@link #ABSENT} and {@link #LATE} raise notifications. {@code present},
 * {@code excused} and {@code leave} are recorded silently — see
 * {@code AttendanceService::fireAttendanceEvent}.
 */
public enum AttendanceStatus {

    PRESENT("present"),
    ABSENT("absent"),
    LATE("late"),
    EXCUSED("excused"),
    LEAVE("leave");

    private final String value;

    AttendanceStatus(String value) {
        this.value = value;
    }

    @JsonValue
    public String getValue() {
        return value;
    }

    @JsonCreator
    public static AttendanceStatus fromValue(String value) {
        return parse(value).orElseThrow(() ->
                new IllegalArgumentException("Unknown attendance status: " + value));
    }

    public static Optional<AttendanceStatus> parse(String value) {
        if (value == null) {
            return Optional.empty();
        }
        return Arrays.stream(values())
                .filter(s -> s.value.equalsIgnoreCase(value))
                .findFirst();
    }

    /** Whether this status counts toward attendance percentage. */
    public boolean countsAsPresent() {
        // Matches how the promotion engine and low-attendance check treat these:
        // only 'present' and 'late' count as the student having attended.
        return this == PRESENT || this == LATE;
    }

    /** Whether marking this status notifies the parent. */
    public boolean isNotifiable() {
        return this == ABSENT || this == LATE;
    }

    @Converter
    public static class AttendanceStatusConverter implements AttributeConverter<AttendanceStatus, String> {
        @Override
        public String convertToDatabaseColumn(AttendanceStatus attribute) {
            return attribute == null ? null : attribute.getValue();
        }

        @Override
        public AttendanceStatus convertToEntityAttribute(String dbData) {
            return parse(dbData).orElse(null);
        }
    }
}
