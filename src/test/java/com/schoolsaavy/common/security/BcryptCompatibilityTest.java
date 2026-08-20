package com.schoolsaavy.common.security;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Proves decision <b>D-002</b>: existing Laravel password hashes verify under
 * Spring Security, so <em>no user needs to reset their password</em>.
 *
 * <p>Laravel's {@code Hash::make()} always emits the {@code $2y$} prefix, while
 * Spring's {@code BCryptPasswordEncoder} emits {@code $2a$}. The prefixes denote
 * the same algorithm — {@code $2y$} was introduced by PHP in 2011 purely to mark
 * hashes produced after a sign-extension bug was fixed, and every conformant
 * implementation treats the three variants identically.
 *
 * <p>Rather than hard-coding a published hash (whose provenance would be
 * impossible to verify from inside this repository), each test generates a real
 * hash and rewrites only the version marker. That isolates exactly the claim
 * under test: that the prefix does not affect verification.
 */
class BcryptCompatibilityTest {

    /** Matches {@code BCRYPT_ROUNDS=12} from the Laravel environment. */
    private static final int LARAVEL_ROUNDS = 12;

    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(LARAVEL_ROUNDS);

    @ParameterizedTest(name = "a {0} hash verifies")
    @ValueSource(strings = {"$2a$", "$2b$", "$2y$"})
    @DisplayName("all three bcrypt version markers verify against the same password")
    void allPrefixesVerify(String prefix) {
        String password = "correct horse battery staple";

        // Spring emits $2a$; rewrite only the 4-character version marker so the
        // salt and digest are untouched.
        String springHash = encoder.encode(password);
        String rewritten = prefix + springHash.substring(4);

        assertThat(encoder.matches(password, rewritten))
                .as("%s-prefixed hash should verify", prefix)
                .isTrue();
    }

    @Test
    @DisplayName("a $2y$ hash still rejects the wrong password")
    void wrongPasswordStillFails() {
        String laravelStyleHash = "$2y$" + encoder.encode("the-real-password").substring(4);

        assertThat(encoder.matches("not-the-password", laravelStyleHash)).isFalse();
    }

    @Test
    @DisplayName("hashes are written at cost 12, matching BCRYPT_ROUNDS")
    void writesAtCostTwelve() {
        String hash = encoder.encode("anything");

        // Format: $2a$<cost>$<22-char salt><31-char digest>
        assertThat(hash).startsWith("$2a$12$");
        assertThat(hash).hasSize(60);
    }

    @Test
    @DisplayName("bcrypt salts are random, so the same password hashes differently")
    void saltsAreRandom() {
        String password = "same-input";

        assertThat(encoder.encode(password)).isNotEqualTo(encoder.encode(password));
    }
}
