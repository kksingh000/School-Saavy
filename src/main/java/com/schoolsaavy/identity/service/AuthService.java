package com.schoolsaavy.identity.service;

import com.schoolsaavy.academics.repository.AcademicYearRepository;
import com.schoolsaavy.common.config.JacksonConfig;
import com.schoolsaavy.common.exception.ApiExceptions;
import com.schoolsaavy.common.security.SanctumTokenService;
import com.schoolsaavy.common.security.TenantResolver;
import com.schoolsaavy.identity.api.dto.AuthDtos;
import com.schoolsaavy.identity.api.dto.ParentChildResponse;
import com.schoolsaavy.identity.api.dto.UserResponse;
import com.schoolsaavy.identity.domain.PersonalAccessToken;
import com.schoolsaavy.identity.domain.School;
import com.schoolsaavy.identity.domain.User;
import com.schoolsaavy.identity.domain.UserType;
import com.schoolsaavy.identity.repository.ParentChildQuery;
import com.schoolsaavy.identity.repository.ParentProfileRepository;
import com.schoolsaavy.identity.repository.SchoolRepository;
import com.schoolsaavy.identity.repository.UserRepository;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Login, logout, refresh and token inspection — the Java counterpart of
 * {@code App\Services\AuthService} plus the response assembly that
 * {@code AuthController} performs inline.
 *
 * <p>Behaviours preserved deliberately:
 * <ul>
 *   <li>the credential lookup filters on {@code user_type} as well as email;</li>
 *   <li>inactive users and members of deactivated schools are rejected at login
 *       <em>and</em> at refresh;</li>
 *   <li>refresh accepts an <strong>expired</strong> token, and mints the new one
 *       <em>before</em> deleting the old — so a failure mid-way leaves the client
 *       with a working token rather than none;</li>
 *   <li>logout revokes only the current token, not every token for the user.</li>
 * </ul>
 */
@Service
public class AuthService {

    /** Bare message returned by a successful login. */
    private static final String LOGIN_SUCCESS = "Login successful";
    private static final String REFRESH_SUCCESS = "Token refreshed successfully";
    private static final String LOGOUT_SUCCESS = "Successfully logged out";

    /** Messages thrown as ValidationException in the source and surfaced verbatim. */
    static final String BAD_CREDENTIALS = "The provided credentials are incorrect.";
    static final String INACTIVE_ACCOUNT = "Your account is inactive. Please contact the administrator.";
    static final String SCHOOL_DEACTIVATED =
            "Your school has been deactivated. Please contact the administration for assistance.";
    static final String INVALID_TOKEN_FORMAT = "Invalid token format.";
    static final String TOKEN_NOT_FOUND = "Token not found or expired.";
    static final String INVALID_TOKEN = "Invalid token.";

    private final UserRepository userRepository;
    private final SchoolRepository schoolRepository;
    private final ParentProfileRepository parentProfileRepository;
    private final ParentChildQuery parentChildQuery;
    private final AcademicYearRepository academicYearRepository;
    private final SanctumTokenService tokenService;
    private final TenantResolver tenantResolver;
    private final UserResponseAssembler userAssembler;
    private final PasswordEncoder passwordEncoder;

    public AuthService(UserRepository userRepository,
                       SchoolRepository schoolRepository,
                       ParentProfileRepository parentProfileRepository,
                       ParentChildQuery parentChildQuery,
                       AcademicYearRepository academicYearRepository,
                       SanctumTokenService tokenService,
                       TenantResolver tenantResolver,
                       UserResponseAssembler userAssembler,
                       PasswordEncoder passwordEncoder) {
        this.userRepository = userRepository;
        this.schoolRepository = schoolRepository;
        this.parentProfileRepository = parentProfileRepository;
        this.parentChildQuery = parentChildQuery;
        this.academicYearRepository = academicYearRepository;
        this.tokenService = tokenService;
        this.tenantResolver = tenantResolver;
        this.userAssembler = userAssembler;
        this.passwordEncoder = passwordEncoder;
    }

    // -------------------------------------------------------------------------
    // Login
    // -------------------------------------------------------------------------

    @Transactional
    public AuthDtos.LoginResponse login(AuthDtos.LoginRequest request) {
        UserType userType = UserType.parse(request.userType())
                .orElseThrow(() -> ApiExceptions.Validation.of("user_type", "The selected user type is invalid."));

        User user = userRepository.findByEmailAndUserType(request.email(), userType)
                .orElseThrow(() -> ApiExceptions.Validation.of("email", BAD_CREDENTIALS));

        // Verify even on the not-found path? No — the source returns the same
        // message for both cases but does not equalise timing, and adding a dummy
        // hash here would be a behavioural change with no client-visible effect.
        if (!passwordEncoder.matches(request.password(), user.getPassword())) {
            throw ApiExceptions.Validation.of("email", BAD_CREDENTIALS);
        }

        if (!user.isActive()) {
            throw ApiExceptions.Validation.of("email", INACTIVE_ACCOUNT);
        }

        School school = null;
        if (user.getUserType().isSchoolScoped()) {
            school = resolveSchool(user).orElse(null);
            // NB: a user with NO school passes this check — the source only
            // rejects when a school exists and is inactive. CheckSchoolStatus
            // later rejects the missing-school case on subsequent requests.
            if (school != null && !school.isActive()) {
                throw ApiExceptions.Validation.of("school", SCHOOL_DEACTIVATED);
            }
        }

        SanctumTokenService.IssuedToken issued = tokenService.createToken(user.getId());

        User loaded = userRepository.findByIdWithProfiles(user.getId()).orElse(user);
        UserResponse userResponse = userAssembler.toResponse(loaded);

        return new AuthDtos.LoginResponse(
                LOGIN_SUCCESS,
                userResponse,
                issued.plainTextToken(),
                expiresAtIso(),
                childrenIfParent(user),
                schoolContext(school),
                academicYearNotification(user, school));
    }

    // -------------------------------------------------------------------------
    // Logout / me
    // -------------------------------------------------------------------------

    /** Revokes only the token that authenticated this request. */
    @Transactional
    public String logout(Long tokenId) {
        if (tokenId != null) {
            tokenService.revokeById(tokenId);
        }
        return LOGOUT_SUCCESS;
    }

    @Transactional(readOnly = true)
    public UserResponse currentUser(Long userId) {
        User user = userRepository.findByIdWithProfiles(userId)
                .orElseThrow(() -> new ApiExceptions.ResourceNotFound("App\\Models\\User", userId));
        return userAssembler.toResponse(user);
    }

    // -------------------------------------------------------------------------
    // Refresh
    // -------------------------------------------------------------------------

    /**
     * Exchanges a token for a new one.
     *
     * <p>Deliberately accepts an <strong>expired</strong> token: the endpoint is
     * public precisely so a client whose token aged out can recover without
     * re-entering credentials. Validity is established by the hash comparison,
     * not by age.
     */
    @Transactional
    public AuthDtos.RefreshResponse refresh(String bearerToken) {
        if (bearerToken == null || bearerToken.isBlank()) {
            throw ApiExceptions.Validation.of("token", "Token not provided.");
        }
        if (bearerToken.indexOf('|') <= 0) {
            throw ApiExceptions.Validation.of("token", INVALID_TOKEN_FORMAT);
        }

        PersonalAccessToken existing = tokenService.findValidToken(bearerToken)
                .orElseThrow(() -> ApiExceptions.Validation.of("token", TOKEN_NOT_FOUND));

        User user = userRepository.findById(existing.getTokenableId())
                .orElseThrow(() -> ApiExceptions.Validation.of("token", "User not found for this token."));

        if (!user.isActive()) {
            throw ApiExceptions.Validation.of("user", INACTIVE_ACCOUNT);
        }

        if (user.getUserType().isSchoolScoped()) {
            School school = resolveSchool(user).orElse(null);
            if (school != null && !school.isActive()) {
                throw ApiExceptions.Validation.of("school", SCHOOL_DEACTIVATED);
            }
        }

        // Order matters: mint first, revoke second. If revocation fails the client
        // still holds a usable token; the reverse would strand them.
        SanctumTokenService.IssuedToken issued = tokenService.createToken(user.getId());
        tokenService.revoke(existing);

        User loaded = userRepository.findByIdWithProfiles(user.getId()).orElse(user);

        return new AuthDtos.RefreshResponse(
                REFRESH_SUCCESS,
                issued.plainTextToken(),
                "Bearer",
                tokenService.expirationMinutes() * 60L,   // seconds
                expiresAtIso(),
                userAssembler.toResponse(loaded),
                childrenIfParent(user));
    }

    // -------------------------------------------------------------------------
    // Token inspection
    // -------------------------------------------------------------------------

    /**
     * {@code GET /api/auth/check}.
     *
     * <p>Expiry is derived from the token's {@code created_at} plus the configured
     * lifetime, because Sanctum never populates {@code expires_at} (A14 / D-003).
     */
    @Transactional(readOnly = true)
    public AuthDtos.CheckTokenResponse checkToken(Long userId, PersonalAccessToken token) {
        int expirationMinutes = tokenService.expirationMinutes();
        Instant now = Instant.now();
        Instant createdAt = token.getCreatedAt();
        Instant expiresAt = token.expiresAt(expirationMinutes);

        boolean expired = now.isAfter(expiresAt);
        long minutesUntilExpiry = expired ? 0 : ChronoUnit.MINUTES.between(now, expiresAt);

        User user = userRepository.findByIdWithProfiles(userId)
                .orElseThrow(() -> new ApiExceptions.ResourceNotFound("App\\Models\\User", userId));

        return new AuthDtos.CheckTokenResponse(
                !expired,
                userAssembler.toResponse(user),
                createdAt == null ? null : iso(createdAt),
                iso(expiresAt),
                minutesUntilExpiry,
                expired,
                iso(now));
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    /**
     * The user's school, resolved the way {@code AuthService::getUserSchool()} does.
     * Reuses {@link TenantResolver} so there is one implementation of the rule.
     */
    private Optional<School> resolveSchool(User user) {
        return tenantResolver.resolveSchoolId(user.getId(), user.getUserType())
                .flatMap(schoolRepository::findById);
    }

    /**
     * The {@code school} block, or null for a super admin.
     *
     * <p>{@code subscription_plan} is always null: the PHP reads
     * {@code $school->subscription_plan}, but {@code schools} has no such column
     * and never did, so Eloquent returns null for the missing attribute. The key
     * is kept because clients may be reading it (A16).
     */
    private AuthDtos.SchoolContextResponse schoolContext(School school) {
        if (school == null) {
            return null;
        }
        return AuthDtos.SchoolContextResponse.of(
                school.getId(), school.getName(), school.getEmail(), school.isActive());
    }

    /** The {@code students} array, present only for parents. */
    private List<ParentChildResponse> childrenIfParent(User user) {
        if (user.getUserType() != UserType.PARENT) {
            return null;
        }
        return parentProfileRepository.findByUserId(user.getId())
                .map(parent -> parentChildQuery.findChildren(parent.getId()))
                .orElse(null);
    }

    /**
     * The login-time nudge shown to a school admin whose school has no academic
     * year configured. Omitted for every other role and whenever a year exists.
     */
    private Map<String, Object> academicYearNotification(User user, School school) {
        if (user.getUserType() != UserType.SCHOOL_ADMIN || school == null) {
            return null;
        }
        if (academicYearRepository.existsBySchoolId(school.getId())) {
            return null;
        }

        Map<String, Object> action = new LinkedHashMap<>();
        action.put("text", "Create Academic Year");
        action.put("url", "/admin/academic-years/create");

        Map<String, Object> notification = new LinkedHashMap<>();
        notification.put("type", "warning");
        notification.put("title", "Academic Year Required");
        notification.put("message", "No academic year has been set up for your school. "
                + "Please create an academic year to enable full functionality of the system.");
        notification.put("action", action);
        notification.put("dismissible", false);
        return notification;
    }

    /** {@code now()->addMinutes($expiration)->toISOString()}. */
    private String expiresAtIso() {
        return iso(Instant.now().plusSeconds(tokenService.expirationMinutes() * 60L));
    }

    /** Carbon's {@code toISOString()} — six fractional digits, {@code Z} suffix. */
    private static String iso(Instant instant) {
        return JacksonConfig.LARAVEL_TIMESTAMP.format(instant.atOffset(ZoneOffset.UTC));
    }
}
