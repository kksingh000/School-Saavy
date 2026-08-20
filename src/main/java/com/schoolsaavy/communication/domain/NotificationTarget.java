package com.schoolsaavy.communication.domain;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import com.schoolsaavy.common.exception.ApiExceptions;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * {@code notifications.target_type} — who a notification is addressed to.
 *
 * <h2>Ten values, five of them published</h2>
 * {@code Notification::getTargetTypes()} publishes five options through
 * {@code GET notifications/config/target-types}, and those are the only ones an
 * admin can pick in the UI. But {@code NotificationService::getRecipients()}
 * switches on <b>ten</b>: the five published ones plus {@code parent},
 * {@code teacher}, {@code student}, {@code all_school_users} and
 * {@code class_all_users}.
 *
 * <p>The extras are not dead. Internal listeners write {@code target_type =>
 * 'parent'} in fifteen places and {@code 'teacher'} in one — that is how a fee
 * reminder or an attendance alert addresses a single person. Modelling only the
 * published five would reject every one of those on write.
 *
 * <p>So all ten are represented, and {@link #isPublished()} marks which appear in
 * the config endpoint. {@code student} and the two {@code *_all_users} values are
 * handled by the source's switch but never produced by it; they are included
 * because existing rows may carry them, and rejecting a stored value on read would
 * be worse than accepting one on write.
 *
 * <p>Each value decides which JSON column the send path reads: {@code target_ids},
 * {@code target_classes}, or neither.
 */
public enum NotificationTarget {

    // --- published in the config endpoint, in its order ----------------------

    ALL_PARENTS("all_parents", "All Parents", true),
    ALL_TEACHERS("all_teachers", "All Teachers", true),
    SPECIFIC_USERS("specific_users", "Specific Users", true),
    CLASS_PARENTS("class_parents", "Class Parents", true),
    CLASS_TEACHERS("class_teachers", "Class Teachers", true),

    // --- internal, written by listeners --------------------------------------

    /** A single parent, addressed by {@code target_ids}. Used 15× in the source. */
    PARENT("parent", "Parent", false),

    /** A single teacher, addressed by {@code target_ids}. */
    TEACHER("teacher", "Teacher", false),

    /** Handled by the source's switch but never written by it. */
    STUDENT("student", "Student", false),

    /** Every parent and teacher in the school. Handled, never written. */
    ALL_SCHOOL_USERS("all_school_users", "All School Users", false),

    /** Every parent and teacher of the given classes. Handled, never written. */
    CLASS_ALL_USERS("class_all_users", "Class All Users", false);

    private final String value;
    private final String label;
    private final boolean published;

    NotificationTarget(String value, String label, boolean published) {
        this.value = value;
        this.label = label;
        this.published = published;
    }

    @JsonValue
    public String getValue() {
        return value;
    }

    public String getLabel() {
        return label;
    }

    /** Whether an admin can choose this in the UI. */
    public boolean isPublished() {
        return published;
    }

    @JsonCreator
    public static NotificationTarget fromValue(String value) {
        return Arrays.stream(values())
                .filter(t -> t.value.equalsIgnoreCase(value))
                .findFirst()
                .orElseThrow(() -> ApiExceptions.Validation.of(
                        "target_type", "The selected target type is invalid."));
    }

    // --- what the send path needs -------------------------------------------

    /** Whether this target reads {@code target_ids}. */
    public boolean requiresUserIds() {
        return this == SPECIFIC_USERS || this == PARENT
                || this == TEACHER || this == STUDENT;
    }

    /** Whether this target reads {@code target_classes}. */
    public boolean requiresClassIds() {
        return this == CLASS_PARENTS || this == CLASS_TEACHERS || this == CLASS_ALL_USERS;
    }

    /** Whether the audience includes parents in scope. */
    public boolean includesParents() {
        return this == ALL_PARENTS || this == CLASS_PARENTS
                || this == ALL_SCHOOL_USERS || this == CLASS_ALL_USERS;
    }

    /** Whether the audience includes teachers in scope. */
    public boolean includesTeachers() {
        return this == ALL_TEACHERS || this == CLASS_TEACHERS
                || this == ALL_SCHOOL_USERS || this == CLASS_ALL_USERS;
    }

    /**
     * The five options {@code GET notifications/config/target-types} returns.
     *
     * <p>Insertion-ordered: PHP associative arrays serialise in insertion order and
     * the client renders the dropdown as given, so a {@code HashMap} would shuffle
     * it between deployments.
     */
    public static Map<String, String> asConfigMap() {
        Map<String, String> config = new LinkedHashMap<>();
        for (NotificationTarget target : values()) {
            if (target.published) {
                config.put(target.value, target.label);
            }
        }
        return config;
    }

    /**
     * Persists {@code getValue()} rather than {@code name()}.
     *
     * <p>{@code @Enumerated(EnumType.STRING)} would store the Java constant name,
     * which is not what the column holds — see {@code EnumConverters} for why every
     * enum column in this schema needs one of these.
     */
    @Converter
    public static class NotificationTargetConverter implements AttributeConverter<NotificationTarget, String> {

        @Override
        public String convertToDatabaseColumn(NotificationTarget attribute) {
            return attribute == null ? null : attribute.getValue();
        }

        @Override
        public NotificationTarget convertToEntityAttribute(String dbData) {
            // Null stays null: fromValue() substitutes a default for absent input,
            // which is right for request parsing and wrong for a nullable column.
            return dbData == null ? null : fromValue(dbData);
        }
    }
}
