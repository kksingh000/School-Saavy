package com.schoolsaavy.identity.api.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.Map;

/**
 * Request and response payloads for {@code /api/auth/*}.
 *
 * <p>Validation messages reproduce Laravel's defaults verbatim, because
 * {@code FormRequest} failures surface them to clients in the 422 body.
 * Laravel renders the {@code :attribute} placeholder from the snake_case field
 * name, e.g. {@code "The user type field is required."}.
 */
public final class AuthDtos {

    private AuthDtos() {
    }

    /**
     * {@code POST /api/auth/login} — {@code LoginRequest}:
     * <pre>
     * 'email'     => 'required|email',
     * 'password'  => 'required|string',
     * 'user_type' => 'required|in:super_admin,school_admin,teacher,parent,student'
     * </pre>
     *
     * <p>{@code user_type} is part of the credential, not a hint: the lookup
     * filters on it, so the wrong value fails the login even with a correct
     * password.
     */
    public record LoginRequest(
            @NotBlank(message = "The email field is required.")
            @Email(message = "The email field must be a valid email address.")
            @JsonProperty("email") String email,

            @NotBlank(message = "The password field is required.")
            @JsonProperty("password") String password,

            @NotBlank(message = "The user type field is required.")
            @Pattern(regexp = "super_admin|school_admin|teacher|parent|student",
                    message = "The selected user type is invalid.")
            @JsonProperty("user_type") String userType
    ) {}

    /**
     * {@code POST /api/auth/login} success — envelope Style A (a bare object, no
     * {@code status} wrapper).
     *
     * <p>Conditional members are omitted rather than null-valued, matching PHP's
     * {@code if (isset(...)) $response[...] = ...}:
     * <ul>
     *   <li>{@code students} — parents only;</li>
     *   <li>{@code school} — every non-super-admin;</li>
     *   <li>{@code notification} — school admins whose school has no academic year.</li>
     * </ul>
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @JsonPropertyOrder({"message", "user", "token", "expires_at", "students", "school", "notification"})
    public record LoginResponse(
            @JsonProperty("message") String message,
            @JsonProperty("user") UserResponse user,
            @JsonProperty("token") String token,
            @JsonProperty("expires_at") String expiresAt,
            @JsonProperty("students") List<ParentChildResponse> students,
            @JsonProperty("school") SchoolContextResponse school,
            @JsonProperty("notification") Map<String, Object> notification
    ) {}

    /**
     * {@code POST /api/auth/refresh} success.
     *
     * <p>Note the field name differs from login: the token is returned as
     * {@code access_token} here but {@code token} there. Both names are kept.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @JsonPropertyOrder({"message", "access_token", "token_type", "expires_in", "expires_at", "user", "students"})
    public record RefreshResponse(
            @JsonProperty("message") String message,
            @JsonProperty("access_token") String accessToken,
            @JsonProperty("token_type") String tokenType,
            @JsonProperty("expires_in") long expiresIn,
            @JsonProperty("expires_at") String expiresAt,
            @JsonProperty("user") UserResponse user,
            @JsonProperty("students") List<ParentChildResponse> students
    ) {}

    /** {@code GET /api/auth/check} — {@code AuthController::checkToken}. */
    @JsonPropertyOrder({"valid", "user", "token_created_at", "token_expires_at",
            "expires_in_minutes", "is_expired", "current_time"})
    public record CheckTokenResponse(
            @JsonProperty("valid") boolean valid,
            @JsonProperty("user") UserResponse user,
            @JsonProperty("token_created_at") String tokenCreatedAt,
            @JsonProperty("token_expires_at") String tokenExpiresAt,
            @JsonProperty("expires_in_minutes") long expiresInMinutes,
            @JsonProperty("is_expired") boolean isExpired,
            @JsonProperty("current_time") String currentTime
    ) {}

    /**
     * The {@code school} block attached to a login/refresh response.
     *
     * <p><strong>{@code subscription_plan} is always null.</strong> The PHP code
     * reads {@code $school->subscription_plan}, but no such column exists on
     * {@code schools} and no migration ever added it — Eloquent silently returns
     * null for the missing attribute. Reproduced rather than dropped, because
     * clients may be reading the key (see A16).
     */
    @JsonPropertyOrder({"id", "name", "email", "subscription_plan", "is_active"})
    public record SchoolContextResponse(
            @JsonProperty("id") Long id,
            @JsonProperty("name") String name,
            @JsonProperty("email") String email,
            @JsonProperty("subscription_plan") String subscriptionPlan,
            @JsonProperty("is_active") boolean active
    ) {
        public static SchoolContextResponse of(Long id, String name, String email, boolean active) {
            return new SchoolContextResponse(id, name, email, null, active);
        }
    }

    /** {@code POST /api/auth/logout} / generic bare-message responses. */
    public record MessageResponse(@JsonProperty("message") String message) {}

    /**
     * The bare-object error body the auth endpoints return on failure, e.g.
     * {@code {"message": "Login failed", "error": "The provided credentials are incorrect."}}.
     *
     * <p>Distinct from the {@code status}/{@code message} envelope used elsewhere —
     * {@code AuthController} catches {@code \Exception} and builds this shape itself.
     */
    @JsonPropertyOrder({"message", "error"})
    public record AuthErrorResponse(
            @JsonProperty("message") String message,
            @JsonProperty("error") String error
    ) {}

    // -------------------------------------------------------------------------
    // Password reset
    // -------------------------------------------------------------------------

    /** {@code POST /api/auth/password/send-otp} — {@code PasswordResetRequest}. */
    public record SendOtpRequest(
            @NotBlank(message = "Email address is required")
            @Email(message = "Please provide a valid email address")
            @JsonProperty("email") String email
    ) {}

    /** {@code POST /api/auth/password/verify-otp} — validated inline in the controller. */
    public record VerifyOtpRequest(
            @NotBlank(message = "The email field is required.")
            @Email(message = "The email field must be a valid email address.")
            @JsonProperty("email") String email,

            @NotBlank(message = "The otp field is required.")
            @Size(min = 6, max = 6, message = "The otp field must be 6 characters.")
            @JsonProperty("otp") String otp
    ) {}

    /**
     * {@code POST /api/auth/password/reset} — {@code ResetPasswordRequest}.
     *
     * <p>Laravel's {@code confirmed} rule requires a matching
     * {@code password_confirmation} field; that pairing is checked in the service
     * because Bean Validation cannot express a cross-field rule on a record
     * component without a class-level constraint.
     */
    public record ResetPasswordRequest(
            @NotBlank(message = "OTP is required")
            @Size(min = 6, max = 6, message = "OTP must be exactly 6 digits")
            @Pattern(regexp = "^[0-9]{6}$", message = "OTP must contain only numbers")
            @JsonProperty("otp") String otp,

            @NotBlank(message = "Email address is required")
            @Email(message = "Please provide a valid email address")
            @JsonProperty("email") String email,

            @NotBlank(message = "New password is required")
            @Size(min = 8, message = "Password must be at least 8 characters")
            @JsonProperty("password") String password,

            @JsonProperty("password_confirmation") String passwordConfirmation
    ) {}

    /** {@code {"valid": true}} payload of a successful OTP verification. */
    public record OtpValidityResponse(@JsonProperty("valid") boolean valid) {}
}
