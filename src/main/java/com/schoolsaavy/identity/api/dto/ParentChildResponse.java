package com.schoolsaavy.identity.api.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

import java.time.Instant;
import java.time.LocalDate;

/**
 * {@code ParentStudentResource} — one child in the {@code students} array
 * returned by login, refresh and {@code GET /api/parent/children}.
 *
 * <p>Backed by {@code ParentService::getParentChildren()}, a hand-written join
 * across {@code parent_student → students → schools}, left-joined to
 * {@code class_student} (active enrolments only) and {@code classes}.
 *
 * <p>{@code class_title} is computed: {@code "{name} - {section}"} when the child
 * is enrolled, otherwise the literal {@code "Not Assigned"}. Note that a child
 * enrolled in a class with a null {@code section} yields a trailing
 * {@code " - "}, which is preserved.
 */
@JsonPropertyOrder({
        "id", "admission_number", "roll_number", "first_name", "last_name",
        "date_of_birth", "gender", "admission_date", "blood_group", "profile_photo",
        "address", "phone", "is_active", "created_at", "updated_at",
        "class_id", "class_name", "class_section", "class_title",
        "school_id", "school_name", "full_name"
})
public record ParentChildResponse(
        @JsonProperty("id") Long id,
        @JsonProperty("admission_number") String admissionNumber,
        @JsonProperty("roll_number") Integer rollNumber,
        @JsonProperty("first_name") String firstName,
        @JsonProperty("last_name") String lastName,
        @JsonProperty("date_of_birth") LocalDate dateOfBirth,
        @JsonProperty("gender") String gender,
        @JsonProperty("admission_date") LocalDate admissionDate,
        @JsonProperty("blood_group") String bloodGroup,
        @JsonProperty("profile_photo") String profilePhoto,
        @JsonProperty("address") String address,
        @JsonProperty("phone") String phone,
        @JsonProperty("is_active") boolean active,
        @JsonProperty("created_at") Instant createdAt,
        @JsonProperty("updated_at") Instant updatedAt,
        @JsonProperty("class_id") Long classId,
        @JsonProperty("class_name") String className,
        @JsonProperty("class_section") String classSection,
        @JsonProperty("class_title") String classTitle,
        @JsonProperty("school_id") Long schoolId,
        @JsonProperty("school_name") String schoolName,
        @JsonProperty("full_name") String fullName
) {

    public static final String NOT_ASSIGNED = "Not Assigned";

    /** Reproduces the resource's {@code class_title} ternary exactly. */
    public static String classTitle(Long classId, String className, String classSection) {
        return classId != null ? className + " - " + classSection : NOT_ASSIGNED;
    }
}
