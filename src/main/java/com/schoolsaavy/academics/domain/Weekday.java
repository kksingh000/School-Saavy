package com.schoolsaavy.academics.domain;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

import java.util.Arrays;
import java.util.Optional;

/**
 * The {@code day_of_week} enum shared by {@code class_schedules} and
 * {@code camera_schedules}: {@code ENUM('monday'…'sunday')}, stored lowercase.
 *
 * <p>Distinct from {@link java.time.DayOfWeek} because the wire and storage form
 * is a lowercase string, and because the ordinal order here starts at Monday — the
 * same as {@code java.time}, so {@link #toJavaDayOfWeek()} is a direct mapping.
 */
public enum Weekday {

    MONDAY("monday"),
    TUESDAY("tuesday"),
    WEDNESDAY("wednesday"),
    THURSDAY("thursday"),
    FRIDAY("friday"),
    SATURDAY("saturday"),
    SUNDAY("sunday");

    private final String value;

    Weekday(String value) {
        this.value = value;
    }

    @JsonValue
    public String getValue() {
        return value;
    }

    @JsonCreator
    public static Weekday fromValue(String value) {
        return parse(value).orElseThrow(() ->
                new IllegalArgumentException("Unknown day of week: " + value));
    }

    public static Optional<Weekday> parse(String value) {
        if (value == null) {
            return Optional.empty();
        }
        return Arrays.stream(values())
                .filter(d -> d.value.equalsIgnoreCase(value))
                .findFirst();
    }

    public java.time.DayOfWeek toJavaDayOfWeek() {
        return java.time.DayOfWeek.of(ordinal() + 1);
    }

    public static Weekday from(java.time.DayOfWeek day) {
        return values()[day.getValue() - 1];
    }

    @Converter
    public static class WeekdayConverter implements AttributeConverter<Weekday, String> {
        @Override
        public String convertToDatabaseColumn(Weekday attribute) {
            return attribute == null ? null : attribute.getValue();
        }

        @Override
        public Weekday convertToEntityAttribute(String dbData) {
            return parse(dbData).orElse(null);
        }
    }
}
