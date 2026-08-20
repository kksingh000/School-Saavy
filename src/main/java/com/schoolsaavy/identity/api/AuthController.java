package com.schoolsaavy.identity.api;

import com.schoolsaavy.common.exception.ApiExceptions;
import com.schoolsaavy.common.security.AuthenticatedUser;
import com.schoolsaavy.common.security.ClientIp;
import com.schoolsaavy.common.security.RateLimiter;
import com.schoolsaavy.identity.api.dto.AuthDtos;
import com.schoolsaavy.identity.domain.PersonalAccessToken;
import com.schoolsaavy.identity.repository.PersonalAccessTokenRepository;
import com.schoolsaavy.identity.service.AuthService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * {@code /api/auth/*} — the Java counterpart of
 * {@code App\Http\Controllers\Auth\AuthController}.
 *
 * <h2>Error contract</h2>
 * These endpoints do <strong>not</strong> use the {@code status}/{@code message}
 * envelope. The PHP controller wraps each action in {@code try/catch (\Exception)}
 * and returns a bare object:
 *
 * <pre>{@code {"message": "Login failed", "error": "<exception message>"}}</pre>
 *
 * with HTTP 401 for login and refresh, 500 for logout and {@code me}. That is
 * reproduced here by catching in the controller rather than delegating to
 * {@code GlobalExceptionHandler} — which would otherwise emit its own 422 for the
 * validation exceptions the service throws.
 *
 * <p>Bean Validation failures on the request body still surface as Laravel's
 * standard 422, because {@code FormRequest} validation runs before the PHP
 * controller body and so is never caught by that {@code try}.
 */
@RestController
@RequestMapping("/api/auth")
@Tag(name = "Authentication")
public class AuthController {

    private static final Logger log = LoggerFactory.getLogger(AuthController.class);

    private final AuthService authService;
    private final PersonalAccessTokenRepository tokenRepository;
    private final RateLimiter rateLimiter;

    public AuthController(AuthService authService,
                          PersonalAccessTokenRepository tokenRepository,
                          RateLimiter rateLimiter) {
        this.authService = authService;
        this.tokenRepository = tokenRepository;
        this.rateLimiter = rateLimiter;
    }

    @PostMapping("/login")
    @Operation(summary = "Authenticate with email, password and user type")
    public ResponseEntity<?> login(@Valid @RequestBody AuthDtos.LoginRequest request,
                                   HttpServletRequest httpRequest) {
        // D-012: the source throttles nothing. Keyed on IP + email so one abusive
        // source cannot lock a victim out of their own account from elsewhere.
        // Throws 429 past the budget; deliberately outside the try, so a rate-limit
        // rejection is not reshaped into a 401 "Login failed".
        rateLimiter.check(RateLimiter.Limit.LOGIN,
                ClientIp.resolve(httpRequest) + ":" + request.email());

        try {
            return ResponseEntity.ok(authService.login(request));
        } catch (ApiExceptions.ApiException e) {
            // Mirrors catch (\Exception $e) -> 401 {"message": "Login failed", ...}
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(new AuthDtos.AuthErrorResponse("Login failed", e.getMessage()));
        }
    }

    @PostMapping("/logout")
    @Operation(summary = "Revoke the token used for this request")
    public ResponseEntity<?> logout(@AuthenticationPrincipal AuthenticatedUser principal) {
        try {
            String message = authService.logout(principal.tokenId());
            return ResponseEntity.ok(new AuthDtos.MessageResponse(message));
        } catch (RuntimeException e) {
            log.error("Logout failed for user {}", principal.userId(), e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(new AuthDtos.AuthErrorResponse("Logout failed", e.getMessage()));
        }
    }

    @GetMapping("/me")
    @Operation(summary = "Current user with their role profile")
    public ResponseEntity<?> me(@AuthenticationPrincipal AuthenticatedUser principal) {
        try {
            // The PHP wraps the resource in a `user` key rather than returning it bare.
            return ResponseEntity.ok(java.util.Map.of(
                    "user", authService.currentUser(principal.userId())));
        } catch (RuntimeException e) {
            log.error("Failed to fetch user details for {}", principal.userId(), e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(new AuthDtos.AuthErrorResponse("Failed to fetch user details", e.getMessage()));
        }
    }

    /**
     * Exchanges a token for a fresh one.
     *
     * <p>Public by design — it accepts an expired token, so it cannot sit behind
     * the authentication guard. The token is read straight off the
     * {@code Authorization} header rather than from the security context.
     */
    @PostMapping("/refresh")
    @Operation(summary = "Exchange a token (possibly expired) for a new one")
    public ResponseEntity<?> refresh(
            @RequestHeader(value = "Authorization", required = false) String authorization) {
        String bearer = stripBearer(authorization);

        if (bearer == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(new AuthDtos.AuthErrorResponse(
                            "Token not provided", "Authorization header missing"));
        }

        try {
            return ResponseEntity.ok(authService.refresh(bearer));
        } catch (ApiExceptions.ApiException e) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(new AuthDtos.AuthErrorResponse("Token refresh failed", e.getMessage()));
        }
    }

    @GetMapping("/check")
    @Operation(summary = "Report whether the current token is still valid")
    public ResponseEntity<?> check(@AuthenticationPrincipal AuthenticatedUser principal) {
        try {
            PersonalAccessToken token = tokenRepository.findById(principal.tokenId())
                    .orElseThrow(() -> new ApiExceptions.Unauthenticated("Invalid token"));

            return ResponseEntity.ok(authService.checkToken(principal.userId(), token));
        } catch (RuntimeException e) {
            // The PHP returns `valid: false` alongside the error rather than a
            // bare message, so clients can branch on one field either way.
            java.util.Map<String, Object> body = new java.util.LinkedHashMap<>();
            body.put("valid", false);
            body.put("message", "Invalid token");
            body.put("error", e.getMessage());
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(body);
        }
    }

    private static String stripBearer(String authorization) {
        if (authorization == null || !authorization.startsWith("Bearer ")) {
            return null;
        }
        String value = authorization.substring("Bearer ".length()).trim();
        return value.isEmpty() ? null : value;
    }
}
