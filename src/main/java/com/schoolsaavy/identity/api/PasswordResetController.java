package com.schoolsaavy.identity.api;

import com.schoolsaavy.common.exception.ApiExceptions;
import com.schoolsaavy.common.security.ClientIp;
import com.schoolsaavy.common.security.RateLimiter;
import com.schoolsaavy.common.web.ApiErrorResponse;
import com.schoolsaavy.common.web.ApiResponse;
import com.schoolsaavy.identity.api.dto.AuthDtos;
import com.schoolsaavy.identity.service.PasswordResetService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * {@code /api/auth/password/*} — the counterpart of
 * {@code App\Http\Controllers\Auth\PasswordResetController}.
 *
 * <p>Unlike {@link AuthController}, these endpoints use the
 * {@code status}/{@code message}/{@code data} envelope, because the PHP class
 * extends {@code BaseController} and calls {@code successResponse()} /
 * {@code errorResponse()}.
 *
 * <h2>Status-code mapping</h2>
 * The source selects the status by <em>substring-matching the exception
 * message</em>:
 *
 * <pre>{@code
 * if (str_contains($message, 'expired'))        { $statusCode = 410; }
 * elseif (str_contains($message, 'Invalid OTP')) { $statusCode = 400; }
 * }</pre>
 *
 * That coupling is fragile but contractual — clients branch on 410 versus 400 —
 * so it is reproduced literally rather than replaced with typed exceptions.
 */
@RestController
@RequestMapping("/api/auth/password")
@Tag(name = "Password reset")
public class PasswordResetController {

    private static final Logger log = LoggerFactory.getLogger(PasswordResetController.class);

    private final PasswordResetService passwordResetService;
    private final RateLimiter rateLimiter;

    public PasswordResetController(PasswordResetService passwordResetService,
                                   RateLimiter rateLimiter) {
        this.passwordResetService = passwordResetService;
        this.rateLimiter = rateLimiter;
    }

    /**
     * {@code POST /api/auth/password/send-otp}.
     *
     * <p>A user type that is not allowed to reset yields 403; anything else
     * failing yields a generic 500 that deliberately hides the cause, matching the
     * source's catch-all.
     */
    @PostMapping("/send-otp")
    @Operation(summary = "Email a 6-digit password reset OTP")
    public ResponseEntity<?> sendOtp(@Valid @RequestBody AuthDtos.SendOtpRequest request,
                                     HttpServletRequest httpRequest) {
        // D-012: unthrottled in the source, which makes this both a mail-bomb
        // vector and an account-enumeration oracle (an unknown email returns a
        // distinct error). Outside the try so a 429 is not masked as a 500.
        rateLimiter.check(RateLimiter.Limit.PASSWORD_OTP,
                ClientIp.resolve(httpRequest) + ":" + request.email());

        try {
            String message = passwordResetService.sendResetOtp(request.email());
            return ResponseEntity.ok(ApiResponse.message(message));
        } catch (ApiExceptions.Forbidden e) {
            // "...not available for this user type" -> 403 with the real message.
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(ApiErrorResponse.of(e.getMessage()));
        } catch (RuntimeException e) {
            log.error("Error sending password reset OTP", e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(ApiErrorResponse.of(
                            "Failed to send password reset OTP. Please try again later."));
        }
    }

    /**
     * {@code POST /api/auth/password/verify-otp}.
     *
     * <p>Checks the code without consuming it, so a client can validate before
     * collecting the new password. Returns {@code data: {"valid": true}} on
     * success and {@code errors: {"valid": false}} with HTTP 400 otherwise.
     */
    @PostMapping("/verify-otp")
    @Operation(summary = "Check an OTP without consuming it")
    public ResponseEntity<?> verifyOtp(@Valid @RequestBody AuthDtos.VerifyOtpRequest request) {
        try {
            boolean valid = passwordResetService.verifyOtp(request.email(), request.otp());

            if (valid) {
                return ResponseEntity.ok(ApiResponse.success(
                        new AuthDtos.OtpValidityResponse(true), "OTP is valid"));
            }
            return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                    .body(ApiErrorResponse.of("Invalid or expired OTP", Map.of("valid", false)));
        } catch (RuntimeException e) {
            log.error("Error verifying OTP", e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(ApiErrorResponse.of("Failed to verify OTP"));
        }
    }

    /**
     * {@code POST /api/auth/password/reset}.
     *
     * <p>Laravel's {@code confirmed} rule is checked here rather than by an
     * annotation: Bean Validation cannot express a cross-field rule on a record
     * component without a class-level constraint, and the 422 body must still name
     * the {@code password} field.
     */
    @PostMapping("/reset")
    @Operation(summary = "Consume an OTP and set a new password")
    public ResponseEntity<?> resetPassword(@Valid @RequestBody AuthDtos.ResetPasswordRequest request) {
        // 'password' => 'required|string|min:8|confirmed'
        if (request.passwordConfirmation() == null
                || !request.passwordConfirmation().equals(request.password())) {
            throw ApiExceptions.Validation.of("password", "Password confirmation does not match");
        }

        try {
            String message = passwordResetService.resetPassword(
                    request.email(), request.otp(), request.password());
            return ResponseEntity.ok(ApiResponse.message(message));
        } catch (RuntimeException e) {
            log.error("Error resetting password", e);
            return ResponseEntity.status(statusFor(e.getMessage()))
                    .body(ApiErrorResponse.of(e.getMessage()));
        }
    }

    /**
     * Reproduces the source's message-substring dispatch. Kept private and
     * documented so the coupling is visible rather than accidental.
     */
    private static HttpStatus statusFor(String message) {
        if (message == null) {
            return HttpStatus.BAD_REQUEST;
        }
        if (message.contains("expired")) {
            return HttpStatus.GONE;             // 410
        }
        return HttpStatus.BAD_REQUEST;          // 400, incl. "Invalid OTP"
    }
}
