package com.schoolsaavy.identity.service;

import com.schoolsaavy.common.exception.ApiExceptions;
import com.schoolsaavy.common.mail.MailService;
import com.schoolsaavy.identity.domain.PasswordResetToken;
import com.schoolsaavy.identity.domain.User;
import com.schoolsaavy.identity.domain.UserType;
import com.schoolsaavy.identity.repository.PasswordResetTokenRepository;
import com.schoolsaavy.identity.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * OTP-based password reset — the counterpart of
 * {@code App\Services\PasswordResetService}.
 *
 * <p>The flow is <strong>OTP-based, not link-based</strong>: a 6-digit code is
 * emailed, bcrypt-hashed into {@code password_reset_tokens.token}, and expires 15
 * minutes after {@code created_at}. Because {@code email} is that table's primary
 * key, requesting a new code replaces any outstanding one.
 *
 * <h2>Deviation: who may reset (D-021 / A15)</h2>
 * The source gates on {@code ['admin', 'teacher', 'parent']}. {@code admin} was
 * removed from the {@code users.user_type} enum by migration
 * {@code 2025_08_20_182413}, which rewrote those rows to {@code school_admin} —
 * but this allow-list was never updated. The effect today is that
 * <strong>school admins cannot reset their password</strong> and receive
 * {@code "Password reset is not available for this user type: school_admin"}.
 *
 * <p>Migrated with {@code admin} read as its post-migration name, so the allowed
 * set is {@code {SCHOOL_ADMIN, TEACHER, PARENT}}. Super admins stay excluded, as
 * in the source.
 */
@Service
public class PasswordResetService {

    private static final Logger log = LoggerFactory.getLogger(PasswordResetService.class);

    /** See class javadoc — {@code admin} interpreted as {@code school_admin}. */
    private static final Set<UserType> RESET_ALLOWED =
            EnumSet.of(UserType.SCHOOL_ADMIN, UserType.TEACHER, UserType.PARENT);

    static final String OTP_SENT_MESSAGE =
            "A 6-digit OTP has been sent to your email. It will expire in 15 minutes.";
    static final String RESET_SUCCESS_MESSAGE = "Password has been reset successfully";
    static final String NO_REQUEST_FOUND = "No password reset request found for this email";
    static final String OTP_EXPIRED = "OTP has expired. Please request a new one.";
    static final String INVALID_OTP = "Invalid OTP";
    static final String USER_NOT_FOUND = "User not found";

    private static final String EXPIRES_IN_LABEL = "15 minutes";
    private static final String SUBJECT = "Password Reset OTP - SchoolSavvy";

    private final UserRepository userRepository;
    private final PasswordResetTokenRepository tokenRepository;
    private final PasswordEncoder passwordEncoder;
    private final MailService mailService;
    private final SecureRandom secureRandom = new SecureRandom();

    public PasswordResetService(UserRepository userRepository,
                                PasswordResetTokenRepository tokenRepository,
                                PasswordEncoder passwordEncoder,
                                MailService mailService) {
        this.userRepository = userRepository;
        this.tokenRepository = tokenRepository;
        this.passwordEncoder = passwordEncoder;
        this.mailService = mailService;
    }

    /**
     * Issues an OTP and emails it.
     *
     * <p>Note this <em>confirms account existence</em>: an unknown email yields
     * "User not found" rather than a generic acknowledgement, and the request
     * validation additionally applies {@code exists:users,email}. That is an
     * enumeration vector, but it is the existing contract — clients rely on the
     * distinct error — so it is preserved and mitigated with rate limiting (D-012)
     * rather than silently changed.
     */
    @Transactional
    public String sendResetOtp(String email) {
        User user = userRepository.findByEmail(email)
                .orElseThrow(() -> new ApiExceptions.BusinessRule(USER_NOT_FOUND));

        if (!RESET_ALLOWED.contains(user.getUserType())) {
            throw new ApiExceptions.Forbidden(
                    "Password reset is not available for this user type: " + user.getUserType().getValue());
        }

        // email is the primary key, so replace rather than accumulate.
        tokenRepository.deleteByEmail(email);

        String otp = generateOtp();
        tokenRepository.save(new PasswordResetToken(email, passwordEncoder.encode(otp), Instant.now()));

        mailService.sendHtml(email, SUBJECT, "password-reset-otp", otpModel(user, otp));

        log.info("Password reset OTP sent to {} ({})", email, user.getUserType().getValue());
        return OTP_SENT_MESSAGE;
    }

    /**
     * Checks an OTP without consuming it.
     *
     * <p>Returns false rather than throwing for every failure mode, matching
     * {@code verifyOtp()}, which catches its own exceptions. An expired token is
     * deleted as a side effect — also as in the source.
     */
    @Transactional
    public boolean verifyOtp(String email, String otp) {
        PasswordResetToken token = tokenRepository.findById(email).orElse(null);
        if (token == null) {
            return false;
        }
        if (token.isExpired(Instant.now())) {
            tokenRepository.deleteByEmail(email);
            return false;
        }
        return passwordEncoder.matches(otp, token.getToken());
    }

    /**
     * Consumes the OTP and sets the new password.
     *
     * <p>Failure messages are load-bearing: {@code PasswordResetController} maps
     * them to status codes by substring — "expired" becomes HTTP 410, "Invalid OTP"
     * becomes 400. Changing the wording would change the status codes clients see.
     */
    @Transactional
    public String resetPassword(String email, String otp, String newPassword) {
        PasswordResetToken token = tokenRepository.findById(email)
                .orElseThrow(() -> new ApiExceptions.BusinessRule(NO_REQUEST_FOUND));

        if (token.isExpired(Instant.now())) {
            tokenRepository.deleteByEmail(email);
            throw new ApiExceptions.BusinessRule(OTP_EXPIRED);
        }

        if (!passwordEncoder.matches(otp, token.getToken())) {
            throw new ApiExceptions.BusinessRule(INVALID_OTP);
        }

        User user = userRepository.findByEmail(email)
                .orElseThrow(() -> new ApiExceptions.BusinessRule(USER_NOT_FOUND));

        user.setPassword(passwordEncoder.encode(newPassword));
        userRepository.save(user);

        tokenRepository.deleteByEmail(email);

        // NOTE: the source does NOT revoke existing access tokens here, so a
        // session opened before the reset stays valid. Preserved — revoking would
        // silently log users out of other devices, which is a product decision.
        log.info("Password reset completed for {} ({})", email, user.getUserType().getValue());
        return RESET_SUCCESS_MESSAGE;
    }

    /** Deletes tokens past their lifetime; wired to the scheduler in Module 2. */
    @Transactional
    public int cleanupExpiredTokens() {
        Instant cutoff = Instant.now().minus(PasswordResetToken.EXPIRY_MINUTES, ChronoUnit.MINUTES);
        int deleted = tokenRepository.deleteExpired(cutoff);
        log.info("Cleaned up {} expired password reset tokens", deleted);
        return deleted;
    }

    // -------------------------------------------------------------------------

    /**
     * {@code str_pad((string) random_int(100000, 999999), 6, '0', STR_PAD_LEFT)}.
     *
     * <p>The range already guarantees six digits, so the pad is a no-op; the
     * important property is that all 900,000 codes are equally likely.
     */
    private String generateOtp() {
        return String.valueOf(100_000 + secureRandom.nextInt(900_000));
    }

    private Map<String, Object> otpModel(User user, String otp) {
        Map<String, Object> model = new LinkedHashMap<>();
        model.put("userName", user.getName());
        // ucfirst(str_replace('_', ' ', $user->user_type)) -> "School admin"
        model.put("userType", humanizeUserType(user.getUserType()));
        model.put("otp", otp);
        model.put("expiresIn", EXPIRES_IN_LABEL);
        model.put("currentYear", LocalDate.now().getYear());
        return model;
    }

    /**
     * Reproduces {@code ucfirst(str_replace('_', ' ', $userType))}.
     *
     * <p>PHP's {@code ucfirst} capitalises only the first character, so
     * {@code school_admin} renders as {@code "School admin"} — not
     * {@code "School Admin"}.
     */
    static String humanizeUserType(UserType userType) {
        if (userType == null) {
            return "";
        }
        String spaced = userType.getValue().replace('_', ' ');
        return Character.toUpperCase(spaced.charAt(0)) + spaced.substring(1);
    }
}
