package com.schoolsaavy.identity.api.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/**
 * {@code UserResource} — the user object returned by login, refresh,
 * {@code /auth/me} and {@code /auth/check}.
 *
 * <pre>{@code
 * [
 *     'id'        => $this->id,
 *     'name'      => $this->name ?? '',
 *     'email'     => $this->email ?? '',
 *     'user_type' => $this->user_type ?? '',
 *     'profile'   => $this->when($this->user_type && $this->getProfile(), ...),
 * ]
 * }</pre>
 *
 * <p>Two details that are easy to lose and are contractual:
 * <ul>
 *   <li>{@code name}, {@code email} and {@code user_type} fall back to the
 *       <strong>empty string</strong>, never null — hence {@code ?? ''}.</li>
 *   <li>{@code profile} uses {@code when()}, so the key is <strong>omitted
 *       entirely</strong> when the user has no role profile row, rather than
 *       being emitted as null.</li>
 * </ul>
 *
 * @param profile the role-specific profile: one of {@link ProfileDtos.SuperAdminProfile},
 *                {@link ProfileDtos.SchoolAdminProfile}, {@link ProfileDtos.TeacherProfile}
 *                or {@link ProfileDtos.ParentProfileResponse}
 */
@JsonPropertyOrder({"id", "name", "email", "user_type", "profile"})
public record UserResponse(
        @JsonProperty("id") Long id,
        @JsonProperty("name") String name,
        @JsonProperty("email") String email,
        @JsonProperty("user_type") String userType,

        // Omitted when absent, reproducing JsonResource::when().
        @JsonInclude(JsonInclude.Include.NON_NULL)
        @JsonProperty("profile") Object profile
) {

    /** Applies the {@code ?? ''} fallbacks. */
    public static UserResponse of(Long id, String name, String email, String userType, Object profile) {
        return new UserResponse(
                id,
                name != null ? name : "",
                email != null ? email : "",
                userType != null ? userType : "",
                profile);
    }
}
