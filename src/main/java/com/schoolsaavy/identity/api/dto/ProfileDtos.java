package com.schoolsaavy.identity.api.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.fasterxml.jackson.databind.JsonNode;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * The role-specific profile objects nested under {@link UserResponse#profile()},
 * one per {@code *Resource} class in the PHP source.
 */
public final class ProfileDtos {

    private ProfileDtos() {
    }

    /** {@code SuperAdminResource}. */
    @JsonPropertyOrder({"id", "phone", "profile_photo", "permissions", "created_at", "updated_at"})
    public record SuperAdminProfile(
            @JsonProperty("id") Long id,
            @JsonProperty("phone") String phone,
            @JsonProperty("profile_photo") String profilePhoto,
            @JsonProperty("permissions") JsonNode permissions,
            @JsonProperty("created_at") Instant createdAt,
            @JsonProperty("updated_at") Instant updatedAt
    ) {}

    /**
     * {@code SchoolAdminResource}.
     *
     * <p>{@code school} uses {@code whenLoaded()}, so it is present only when the
     * relation was eager-loaded. On the auth endpoints it always is —
     * {@code AuthService} loads {@code schoolAdmin.school} — so it is emitted here.
     */
    @JsonPropertyOrder({"id", "phone", "profile_photo", "permissions", "school", "created_at", "updated_at"})
    public record SchoolAdminProfile(
            @JsonProperty("id") Long id,
            @JsonProperty("phone") String phone,
            @JsonProperty("profile_photo") String profilePhoto,
            @JsonProperty("permissions") JsonNode permissions,
            @JsonInclude(JsonInclude.Include.NON_NULL)
            @JsonProperty("school") SchoolResponse school,
            @JsonProperty("created_at") Instant createdAt,
            @JsonProperty("updated_at") Instant updatedAt
    ) {}

    /**
     * {@code TeacherResource}.
     *
     * <p>Details carried over verbatim:
     * <ul>
     *   <li>{@code name} and {@code email} come from the linked user and fall back
     *       to the literals {@code "No User Account"} / {@code "No Email"};</li>
     *   <li>{@code date_of_birth} and {@code joining_date} are explicitly
     *       {@code ->format('Y-m-d')}, so they are bare dates, not timestamps;</li>
     *   <li>{@code is_active} mirrors the <em>user's</em> flag, defaulting to true
     *       when there is no user row.</li>
     * </ul>
     * {@code classes}, {@code classes_count} and {@code statistics} are
     * conditionally present and are populated by the teacher endpoints in later
     * modules; they are omitted here.
     */
    @JsonPropertyOrder({
            "id", "user_id", "employee_id", "name", "email", "phone",
            "date_of_birth", "joining_date", "years_of_experience", "gender",
            "qualification", "specializations", "profile_photo", "profile_photo_url",
            "address", "is_active", "school", "created_at", "updated_at"
    })
    public record TeacherProfile(
            @JsonProperty("id") Long id,
            @JsonProperty("user_id") Long userId,
            @JsonProperty("employee_id") String employeeId,
            @JsonProperty("name") String name,
            @JsonProperty("email") String email,
            @JsonProperty("phone") String phone,
            @JsonProperty("date_of_birth") LocalDate dateOfBirth,
            @JsonProperty("joining_date") LocalDate joiningDate,
            @JsonProperty("years_of_experience") long yearsOfExperience,
            @JsonProperty("gender") String gender,
            @JsonProperty("qualification") String qualification,
            @JsonProperty("specializations") JsonNode specializations,
            @JsonProperty("profile_photo") String profilePhoto,
            @JsonProperty("profile_photo_url") String profilePhotoUrl,
            @JsonProperty("address") String address,
            @JsonProperty("is_active") boolean active,
            @JsonInclude(JsonInclude.Include.NON_NULL)
            @JsonProperty("school") SchoolResponse school,
            @JsonProperty("created_at") Instant createdAt,
            @JsonProperty("updated_at") Instant updatedAt
    ) {
        public static final String NO_USER_ACCOUNT = "No User Account";
        public static final String NO_EMAIL = "No Email";
    }

    /**
     * {@code ParentResource}.
     *
     * <p>{@code students} is {@code whenLoaded}; on the auth endpoints the richer
     * {@link ParentChildResponse} list is returned at the top level of the login
     * response instead, so this stays omitted.
     */
    @JsonPropertyOrder({
            "id", "phone", "alternate_phone", "gender", "occupation",
            "profile_photo", "address", "relationship", "students",
            "created_at", "updated_at"
    })
    public record ParentProfileResponse(
            @JsonProperty("id") Long id,
            @JsonProperty("phone") String phone,
            @JsonProperty("alternate_phone") String alternatePhone,
            @JsonProperty("gender") String gender,
            @JsonProperty("occupation") String occupation,
            @JsonProperty("profile_photo") String profilePhoto,
            @JsonProperty("address") String address,
            @JsonProperty("relationship") String relationship,
            @JsonInclude(JsonInclude.Include.NON_NULL)
            @JsonProperty("students") List<Object> students,
            @JsonProperty("created_at") Instant createdAt,
            @JsonProperty("updated_at") Instant updatedAt
    ) {}

    /** {@code SchoolResource}. */
    @JsonPropertyOrder({
            "id", "name", "code", "address", "phone", "email",
            "website", "logo", "is_active", "created_at", "updated_at"
    })
    public record SchoolResponse(
            @JsonProperty("id") Long id,
            @JsonProperty("name") String name,
            @JsonProperty("code") String code,
            @JsonProperty("address") String address,
            @JsonProperty("phone") String phone,
            @JsonProperty("email") String email,
            @JsonProperty("website") String website,
            @JsonProperty("logo") String logo,
            @JsonProperty("is_active") boolean active,
            @JsonProperty("created_at") Instant createdAt,
            @JsonProperty("updated_at") Instant updatedAt
    ) {}
}
