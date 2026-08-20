package com.schoolsaavy.identity.api;

import com.schoolsaavy.common.exception.ApiExceptions;
import com.schoolsaavy.common.security.AuthenticatedUser;
import com.schoolsaavy.common.web.ApiErrorResponse;
import com.schoolsaavy.common.web.ApiResponse;
import com.schoolsaavy.identity.service.ProfileService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.Map;

/**
 * {@code /api/profile/*} — the counterpart of
 * {@code App\Http\Controllers\ProfileController}.
 *
 * <p>Uses the {@code status}/{@code message}/{@code data} envelope, since the PHP
 * class extends {@code BaseController}.
 *
 * <p>{@code update} and {@code uploadPhoto} accept {@code multipart/form-data}
 * because they carry a file; the source declares {@code profile_photo} as an
 * {@code image} rule on the same request as the scalar fields.
 */
@RestController
@RequestMapping("/api/profile")
@Tag(name = "Profile")
@Validated
public class ProfileController {

    private static final Logger log = LoggerFactory.getLogger(ProfileController.class);

    private final ProfileService profileService;

    public ProfileController(ProfileService profileService) {
        this.profileService = profileService;
    }

    @GetMapping
    @Operation(summary = "Current user profile plus school statistics")
    public ResponseEntity<?> show(@AuthenticationPrincipal AuthenticatedUser principal) {
        try {
            Map<String, Object> payload =
                    profileService.show(principal.userId(), principal.userType());
            return ResponseEntity.ok(ApiResponse.success(payload, "Profile retrieved successfully"));
        } catch (RuntimeException e) {
            // The source's catch-all returns 500 with the raw exception message.
            log.error("Failed to load profile for user {}", principal.userId(), e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(ApiErrorResponse.of(e.getMessage()));
        }
    }

    /**
     * {@code PUT /api/profile}.
     *
     * <p>Every field is optional ({@code sometimes}); an absent parameter leaves the
     * value unchanged.
     */
    @PutMapping(consumes = {MediaType.MULTIPART_FORM_DATA_VALUE, MediaType.APPLICATION_FORM_URLENCODED_VALUE})
    @Operation(summary = "Update name, phone and/or profile photo")
    public ResponseEntity<?> update(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @RequestParam(value = "name", required = false)
            @Size(max = 255, message = "The name field must not be greater than 255 characters.") String name,
            @RequestParam(value = "phone", required = false)
            @Size(max = 20, message = "The phone field must not be greater than 20 characters.") String phone,
            @RequestPart(value = "profile_photo", required = false) MultipartFile profilePhoto) {
        try {
            var user = profileService.update(
                    principal.userId(), principal.userType(), name, phone, profilePhoto);
            return ResponseEntity.ok(ApiResponse.success(user, "Profile updated successfully"));
        } catch (ApiExceptions.Validation e) {
            throw e;   // let the handler emit Laravel's 422
        } catch (RuntimeException e) {
            log.error("Failed to update profile for user {}", principal.userId(), e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(ApiErrorResponse.of(e.getMessage()));
        }
    }

    @PostMapping(value = "/photo", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "Replace the profile photo")
    public ResponseEntity<?> uploadPhoto(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @RequestPart("profile_photo") MultipartFile profilePhoto) {
        try {
            Map<String, String> payload = profileService.uploadPhoto(
                    principal.userId(), principal.userType(), profilePhoto);
            return ResponseEntity.ok(
                    ApiResponse.success(payload, "Profile photo uploaded successfully"));
        } catch (ApiExceptions.ResourceNotFound e) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(ApiErrorResponse.of("Profile not found"));
        } catch (ApiExceptions.Validation e) {
            throw e;
        } catch (RuntimeException e) {
            log.error("Failed to upload photo for user {}", principal.userId(), e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(ApiErrorResponse.of(e.getMessage()));
        }
    }

    /**
     * {@code PUT /api/profile/password}.
     *
     * <p>A wrong current password returns <strong>401</strong> with an
     * {@code errors} block — unusual for a credential check on an already
     * authenticated request, but the existing contract.
     */
    @PutMapping("/password")
    @Operation(summary = "Change the current user's password")
    public ResponseEntity<?> changePassword(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @RequestBody ChangePasswordRequest request) {

        // 'new_password' => 'required|string|min:8|confirmed'
        if (request.newPasswordConfirmation() == null
                || !request.newPasswordConfirmation().equals(request.newPassword())) {
            throw ApiExceptions.Validation.of("new_password",
                    "The new password field confirmation does not match.");
        }

        try {
            profileService.changePassword(
                    principal.userId(), request.currentPassword(), request.newPassword());
            return ResponseEntity.ok(ApiResponse.message("Password changed successfully"));
        } catch (ApiExceptions.Unauthenticated e) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(ApiErrorResponse.of("Current password is incorrect",
                            Map.of("current_password",
                                    java.util.List.of("The provided password is incorrect"))));
        } catch (RuntimeException e) {
            log.error("Failed to change password for user {}", principal.userId(), e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(ApiErrorResponse.of(e.getMessage()));
        }
    }

    @GetMapping("/statistics")
    @Operation(summary = "Student, teacher, class and parent counts for the user's school")
    public ResponseEntity<?> statistics(@AuthenticationPrincipal AuthenticatedUser principal) {
        try {
            Map<String, Long> stats =
                    profileService.statistics(principal.userId(), principal.userType());
            return ResponseEntity.ok(
                    ApiResponse.success(stats, "Statistics retrieved successfully"));
        } catch (ApiExceptions.ResourceNotFound e) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(ApiErrorResponse.of("School not found"));
        } catch (RuntimeException e) {
            log.error("Failed to load statistics for user {}", principal.userId(), e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(ApiErrorResponse.of(e.getMessage()));
        }
    }

    /** Body of {@code PUT /api/profile/password}. */
    public record ChangePasswordRequest(
            @NotBlank(message = "The current password field is required.")
            @com.fasterxml.jackson.annotation.JsonProperty("current_password")
            String currentPassword,

            @NotBlank(message = "The new password field is required.")
            @Size(min = 8, message = "The new password field must be at least 8 characters.")
            @com.fasterxml.jackson.annotation.JsonProperty("new_password")
            String newPassword,

            @com.fasterxml.jackson.annotation.JsonProperty("new_password_confirmation")
            String newPasswordConfirmation
    ) {}
}
