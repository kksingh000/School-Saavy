package com.schoolsaavy.identity.domain;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

import java.util.Arrays;
import java.util.Optional;

/**
 * The {@code gender} enum shared by {@code teachers}, {@code parents} and
 * {@code students}: {@code ENUM('male','female','other')}, stored lowercase.
 */
public enum Gender {

    MALE("male"),
    FEMALE("female"),
    OTHER("other");

    private final String value;

    Gender(String value) {
        this.value = value;
    }

    @JsonValue
    public String getValue() {
        return value;
    }

    @JsonCreator
    public static Gender fromValue(String value) {
        return parse(value).orElseThrow(() ->
                new IllegalArgumentException("Unknown gender: " + value));
    }

    public static Optional<Gender> parse(String value) {
        if (value == null) {
            return Optional.empty();
        }
        return Arrays.stream(values())
                .filter(g -> g.value.equalsIgnoreCase(value))
                .findFirst();
    }
}
