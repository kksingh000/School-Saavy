package com.schoolsaavy.identity.service;

import com.schoolsaavy.common.exception.ApiExceptions;
import com.schoolsaavy.common.mail.MailService;
import com.schoolsaavy.identity.domain.PasswordResetToken;
import com.schoolsaavy.identity.domain.User;
import com.schoolsaavy.identity.domain.UserType;
import com.schoolsaavy.identity.repository.PasswordResetTokenRepository;
import com.schoolsaavy.identity.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Covers the OTP lifecycle and the role gate that D-021 corrects. */
class PasswordResetServiceTest {

    private static final String EMAIL = "teacher@example.test";

    private UserRepository userRepository;
    private PasswordResetTokenRepository tokenRepository;
    private MailService mailService;
    private PasswordEncoder encoder;
    private PasswordResetService service;

    @BeforeEach
    void setUp() {
        userRepository = mock(UserRepository.class);
        tokenRepository = mock(PasswordResetTokenRepository.class);
        mailService = mock(MailService.class);
        // A real encoder: OTP hashing and verification are the behaviour under test.
        encoder = new BCryptPasswordEncoder(4);   // low cost keeps the suite fast
        service = new PasswordResetService(userRepository, tokenRepository, encoder, mailService);
    }

    private User userOf(UserType type) {
        User user = new User("Test User", EMAIL, type, encoder.encode("old-password"));
        user.setId(1L);
        return user;
    }

    @Nested
    @DisplayName("Who may reset (D-021 / A15)")
    class RoleGate {

        @ParameterizedTest(name = "{0} may request an OTP")
        @EnumSource(value = UserType.class, names = {"SCHOOL_ADMIN", "TEACHER", "PARENT"})
        @DisplayName("the allowed roles can request a reset")
        void allowedRoles(UserType type) {
            when(userRepository.findByEmail(EMAIL)).thenReturn(Optional.of(userOf(type)));

            assertThat(service.sendResetOtp(EMAIL))
                    .isEqualTo(PasswordResetService.OTP_SENT_MESSAGE);
            verify(mailService).sendHtml(eq(EMAIL), anyString(), eq("password-reset-otp"), any());
        }

        @Test
        @DisplayName("SCHOOL_ADMIN is allowed — the source's stale 'admin' literal locked them out")
        void schoolAdminIsUnblocked() {
            when(userRepository.findByEmail(EMAIL)).thenReturn(Optional.of(userOf(UserType.SCHOOL_ADMIN)));

            // In the PHP this throws:
            //   "Password reset is not available for this user type: school_admin"
            // because the allow-list still names the retired 'admin' role.
            assertThat(service.sendResetOtp(EMAIL)).isNotNull();
        }

        @Test
        @DisplayName("SUPER_ADMIN is rejected with 403, as in the source")
        void superAdminRejected() {
            when(userRepository.findByEmail(EMAIL)).thenReturn(Optional.of(userOf(UserType.SUPER_ADMIN)));

            assertThatThrownBy(() -> service.sendResetOtp(EMAIL))
                    .isInstanceOf(ApiExceptions.Forbidden.class)
                    .hasMessageContaining("not available for this user type: super_admin");

            verify(mailService, never()).sendHtml(anyString(), anyString(), anyString(), any());
        }

        @Test
        @DisplayName("an unknown email is rejected rather than silently accepted")
        void unknownEmail() {
            when(userRepository.findByEmail(EMAIL)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.sendResetOtp(EMAIL))
                    .isInstanceOf(ApiExceptions.BusinessRule.class)
                    .hasMessage(PasswordResetService.USER_NOT_FOUND);
        }
    }

    @Nested
    @DisplayName("OTP issuance")
    class Issuance {

        @Test
        @DisplayName("stores a bcrypt hash of a 6-digit code, never the code itself")
        void storesHashedOtp() {
            when(userRepository.findByEmail(EMAIL)).thenReturn(Optional.of(userOf(UserType.TEACHER)));

            service.sendResetOtp(EMAIL);

            ArgumentCaptor<PasswordResetToken> tokenCaptor =
                    ArgumentCaptor.forClass(PasswordResetToken.class);
            verify(tokenRepository).save(tokenCaptor.capture());

            @SuppressWarnings("unchecked")
            ArgumentCaptor<Map<String, Object>> modelCaptor = ArgumentCaptor.forClass(Map.class);
            verify(mailService).sendHtml(eq(EMAIL), anyString(), anyString(), modelCaptor.capture());

            String emailedOtp = (String) modelCaptor.getValue().get("otp");
            assertThat(emailedOtp).matches("[0-9]{6}");

            String stored = tokenCaptor.getValue().getToken();
            assertThat(stored).startsWith("$2a$").isNotEqualTo(emailedOtp);
            assertThat(encoder.matches(emailedOtp, stored)).isTrue();
        }

        @Test
        @DisplayName("deletes any outstanding token first, since email is the primary key")
        void replacesExistingToken() {
            when(userRepository.findByEmail(EMAIL)).thenReturn(Optional.of(userOf(UserType.PARENT)));

            service.sendResetOtp(EMAIL);

            verify(tokenRepository).deleteByEmail(EMAIL);
        }

        @Test
        @DisplayName("humanises user_type the way PHP's ucfirst does — 'School admin', not 'School Admin'")
        void humanisedUserType() {
            assertThat(PasswordResetService.humanizeUserType(UserType.SCHOOL_ADMIN))
                    .isEqualTo("School admin");
            assertThat(PasswordResetService.humanizeUserType(UserType.TEACHER))
                    .isEqualTo("Teacher");
        }
    }

    @Nested
    @DisplayName("Verification and consumption")
    class Verification {

        private PasswordResetToken tokenFor(String otp, Instant createdAt) {
            return new PasswordResetToken(EMAIL, encoder.encode(otp), createdAt);
        }

        @Test
        @DisplayName("verifyOtp accepts a correct, unexpired code without consuming it")
        void verifyAccepts() {
            when(tokenRepository.findById(EMAIL))
                    .thenReturn(Optional.of(tokenFor("123456", Instant.now())));

            assertThat(service.verifyOtp(EMAIL, "123456")).isTrue();
            verify(tokenRepository, never()).deleteByEmail(anyString());
        }

        @Test
        @DisplayName("verifyOtp rejects a wrong code")
        void verifyRejectsWrongCode() {
            when(tokenRepository.findById(EMAIL))
                    .thenReturn(Optional.of(tokenFor("123456", Instant.now())));

            assertThat(service.verifyOtp(EMAIL, "999999")).isFalse();
        }

        @Test
        @DisplayName("verifyOtp deletes an expired token and returns false")
        void verifyPurgesExpired() {
            Instant stale = Instant.now().minus(PasswordResetToken.EXPIRY_MINUTES + 1, ChronoUnit.MINUTES);
            when(tokenRepository.findById(EMAIL)).thenReturn(Optional.of(tokenFor("123456", stale)));

            assertThat(service.verifyOtp(EMAIL, "123456")).isFalse();
            verify(tokenRepository).deleteByEmail(EMAIL);
        }

        @Test
        @DisplayName("verifyOtp returns false when no request is outstanding")
        void verifyNoToken() {
            when(tokenRepository.findById(EMAIL)).thenReturn(Optional.empty());

            assertThat(service.verifyOtp(EMAIL, "123456")).isFalse();
        }

        @Test
        @DisplayName("resetPassword rehashes the new password and consumes the token")
        void resetSucceeds() {
            User user = userOf(UserType.TEACHER);
            when(tokenRepository.findById(EMAIL))
                    .thenReturn(Optional.of(tokenFor("123456", Instant.now())));
            when(userRepository.findByEmail(EMAIL)).thenReturn(Optional.of(user));

            String message = service.resetPassword(EMAIL, "123456", "new-password-8");

            assertThat(message).isEqualTo(PasswordResetService.RESET_SUCCESS_MESSAGE);
            assertThat(encoder.matches("new-password-8", user.getPassword())).isTrue();
            verify(userRepository).save(user);
            verify(tokenRepository).deleteByEmail(EMAIL);
        }

        @Test
        @DisplayName("an expired token yields a message containing 'expired' — the controller maps that to 410")
        void expiredMessageDrivesStatusCode() {
            Instant stale = Instant.now().minus(PasswordResetToken.EXPIRY_MINUTES + 1, ChronoUnit.MINUTES);
            when(tokenRepository.findById(EMAIL)).thenReturn(Optional.of(tokenFor("123456", stale)));

            assertThatThrownBy(() -> service.resetPassword(EMAIL, "123456", "new-password-8"))
                    .isInstanceOf(ApiExceptions.BusinessRule.class)
                    .hasMessage(PasswordResetService.OTP_EXPIRED)
                    // The controller does str_contains($message, 'expired') -> 410.
                    .hasMessageContaining("expired");
        }

        @Test
        @DisplayName("a wrong OTP yields exactly 'Invalid OTP', which the controller maps to 400")
        void invalidOtpMessage() {
            when(tokenRepository.findById(EMAIL))
                    .thenReturn(Optional.of(tokenFor("123456", Instant.now())));

            assertThatThrownBy(() -> service.resetPassword(EMAIL, "000000", "new-password-8"))
                    .isInstanceOf(ApiExceptions.BusinessRule.class)
                    .hasMessage(PasswordResetService.INVALID_OTP);
        }

        @Test
        @DisplayName("resetting with no outstanding request is rejected")
        void noOutstandingRequest() {
            when(tokenRepository.findById(EMAIL)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.resetPassword(EMAIL, "123456", "new-password-8"))
                    .isInstanceOf(ApiExceptions.BusinessRule.class)
                    .hasMessage(PasswordResetService.NO_REQUEST_FOUND);
        }
    }
}
