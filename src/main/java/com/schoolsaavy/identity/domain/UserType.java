package com.schoolsaavy.identity.domain;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

import java.util.Arrays;
import java.util.Optional;

/**
 * The {@code users.user_type} enum.
 *
 * <p>Final DB enum after migration {@code 2025_08_20_182413}:
 * {@code ENUM('super_admin','school_admin','teacher','parent','student')}.
 * The original {@code 'admin'} value was removed by that migration, which also
 * rewrote every {@code admin} row to {@code school_admin}.
 *
 * <p>The stored values are lower_snake_case and are what clients send in the
 * {@code user_type} login field, so {@link #getValue()} — not {@link #name()} —
 * is the wire representation.
 *
 * <p>{@link #STUDENT} is present in the schema but unusable: {@code students} has
 * no {@code user_id} column, so a student has no credentials (see A13 / D-018).
 */
public enum UserType {

    SUPER_ADMIN("super_admin"),
    SCHOOL_ADMIN("school_admin"),
    TEACHER("teacher"),
    PARENT("parent"),
    STUDENT("student");

    private final String value;

    UserType(String value) {
        this.value = value;
    }

    @JsonValue
    public String getValue() {
        return value;
    }

    /** Spring Security authority name, e.g. {@code ROLE_SCHOOL_ADMIN}. */
    public String authority() {
        return "ROLE_" + name();
    }

    @JsonCreator
    public static UserType fromValue(String value) {
        return parse(value).orElseThrow(() ->
                new IllegalArgumentException("Unknown user_type: " + value));
    }

    public static Optional<UserType> parse(String value) {
        if (value == null) {
            return Optional.empty();
        }
        return Arrays.stream(values())
                .filter(t -> t.value.equalsIgnoreCase(value))
                .findFirst();
    }

    /** Super admins are not scoped to a school; every other type is. */
    public boolean isSchoolScoped() {
        return this != SUPER_ADMIN;
    }
}
