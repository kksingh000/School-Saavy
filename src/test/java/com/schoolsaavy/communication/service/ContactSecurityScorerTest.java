package com.schoolsaavy.communication.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pins the contact-form bot scoring.
 *
 * <p>The score gates nothing — the source disabled filtering — so these tests
 * guard the <em>number and its reasons</em>, which is what a human sees when
 * triaging the admin queue.
 */
class ContactSecurityScorerTest {

    private static final Instant NOW = Instant.parse("2026-08-19T12:00:00Z");

    /** A submission that trips no rule at all. */
    private static ContactSecurityScorer.Input clean() {
        return new ContactSecurityScorer.Input(
                "principal@springfield-elementary.edu",
                "Springfield Elementary School District",
                "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36",
                NOW.getEpochSecond() - 120,   // two minutes to fill the form
                true);
    }

    private static ContactSecurityScorer.Score score(ContactSecurityScorer.Input input) {
        return ContactSecurityScorer.score(input, NOW);
    }

    @Nested
    @DisplayName("Individual rules")
    class Rules {

        @Test
        @DisplayName("a plausible submission scores zero")
        void cleanSubmission() {
            var result = score(clean());

            assertThat(result.totalScore()).isZero();
            assertThat(result.flags()).isEmpty();
            assertThat(result.riskLevel()).isEqualTo("low");
        }

        @Test
        @DisplayName("a missing user agent costs 20")
        void missingUserAgent() {
            var input = new ContactSecurityScorer.Input(
                    "principal@springfield.edu", "Springfield Elementary District",
                    null, NOW.getEpochSecond() - 120, true);

            assertThat(score(input).totalScore()).isEqualTo(20);
            assertThat(score(input).flags()).containsExactly("Missing user agent");
        }

        @Test
        @DisplayName("a short user agent costs 10, not 20")
        void shortUserAgent() {
            var input = new ContactSecurityScorer.Input(
                    "principal@springfield.edu", "Springfield Elementary District",
                    "curl/8.4.0", NOW.getEpochSecond() - 120, true);

            assertThat(score(input).totalScore()).isEqualTo(10);
        }

        @Test
        @DisplayName("completing the form in under 10 seconds costs 25")
        void tooFast() {
            var input = new ContactSecurityScorer.Input(
                    "principal@springfield.edu", "Springfield Elementary District",
                    clean().userAgent(), NOW.getEpochSecond() - 3, true);

            assertThat(score(input).totalScore()).isEqualTo(25);
            assertThat(score(input).flags()).containsExactly("Too fast completion");
        }

        @Test
        @DisplayName("taking over an hour costs 10")
        void tooSlow() {
            var input = new ContactSecurityScorer.Input(
                    "principal@springfield.edu", "Springfield Elementary District",
                    clean().userAgent(), NOW.getEpochSecond() - 4000, true);

            assertThat(score(input).totalScore()).isEqualTo(10);
            assertThat(score(input).flags()).containsExactly("Very slow completion");
        }

        @Test
        @DisplayName("exactly 10 seconds is not 'too fast' — the bound is exclusive")
        void tenSecondsIsFine() {
            var input = new ContactSecurityScorer.Input(
                    "principal@springfield.edu", "Springfield Elementary District",
                    clean().userAgent(), NOW.getEpochSecond() - 10, true);

            assertThat(score(input).totalScore()).isZero();
        }

        @Test
        @DisplayName("a letters-then-digits email on a common TLD costs 10")
        void simpleEmailPattern() {
            var input = new ContactSecurityScorer.Input(
                    "john123@gmail.com", "Springfield Elementary District",
                    clean().userAgent(), NOW.getEpochSecond() - 120, true);

            assertThat(score(input).totalScore()).isEqualTo(10);
            assertThat(score(input).flags()).containsExactly("Simple email pattern");
        }

        @Test
        @DisplayName("the email pattern is case-sensitive, as PHP's preg_match is")
        void emailPatternCaseSensitive() {
            var input = new ContactSecurityScorer.Input(
                    "John123@gmail.com", "Springfield Elementary District",
                    clean().userAgent(), NOW.getEpochSecond() - 120, true);

            assertThat(score(input).totalScore())
                    .as("no /i flag in the source, so an uppercase letter dodges the rule")
                    .isZero();
        }

        @Test
        @DisplayName("a missing Accept header costs 5")
        void missingAcceptHeader() {
            var input = new ContactSecurityScorer.Input(
                    "principal@springfield.edu", "Springfield Elementary District",
                    clean().userAgent(), NOW.getEpochSecond() - 120, false);

            assertThat(score(input).totalScore()).isEqualTo(5);
            assertThat(score(input).flags()).containsExactly("Missing 1 browser headers");
        }
    }

    @Nested
    @DisplayName("The school-name rule needs BOTH conditions")
    class SchoolName {

        @Test
        @DisplayName("a short generic name costs 20")
        void shortAndGeneric() {
            var input = new ContactSecurityScorer.Input(
                    "principal@springfield.edu", "Test",
                    clean().userAgent(), NOW.getEpochSecond() - 120, true);

            assertThat(score(input).totalScore()).isEqualTo(20);
            assertThat(score(input).flags()).containsExactly("Generic school name");
        }

        @Test
        @DisplayName("a LONG name containing a generic word is not flagged")
        void genericButLong() {
            // "school" is in the suspicious list, but the source requires the name
            // to be under 10 characters as well — so most real schools pass.
            var input = new ContactSecurityScorer.Input(
                    "principal@springfield.edu", "Springfield High School",
                    clean().userAgent(), NOW.getEpochSecond() - 120, true);

            assertThat(score(input).totalScore()).isZero();
        }

        @Test
        @DisplayName("a short name with no generic word is not flagged")
        void shortButSpecific() {
            var input = new ContactSecurityScorer.Input(
                    "principal@springfield.edu", "Eton",
                    clean().userAgent(), NOW.getEpochSecond() - 120, true);

            assertThat(score(input).totalScore())
                    .as("short alone is not suspicious — the source needs both")
                    .isZero();
        }

        @Test
        @DisplayName("the rule scores once, not once per matching word")
        void scoresOnce() {
            // "test" and "demo" both appear, but the loop breaks on first match.
            var input = new ContactSecurityScorer.Input(
                    "principal@springfield.edu", "testdemo",
                    clean().userAgent(), NOW.getEpochSecond() - 120, true);

            assertThat(score(input).totalScore()).isEqualTo(20);
        }

        @Test
        @DisplayName("matching is case-insensitive")
        void caseInsensitive() {
            var input = new ContactSecurityScorer.Input(
                    "principal@springfield.edu", "DEMO",
                    clean().userAgent(), NOW.getEpochSecond() - 120, true);

            assertThat(score(input).totalScore()).isEqualTo(20);
        }
    }

    @Nested
    @DisplayName("Risk thresholds")
    class RiskLevels {

        private String riskFor(int targetScore, ContactSecurityScorer.Input input) {
            var result = score(input);
            assertThat(result.totalScore()).isEqualTo(targetScore);
            return result.riskLevel();
        }

        @Test
        @DisplayName("30 is still low — the boundary is exclusive")
        void thirtyIsLow() {
            // 20 (missing UA) + 10 (simple email) = 30
            var input = new ContactSecurityScorer.Input(
                    "john123@gmail.com", "Springfield Elementary District",
                    null, NOW.getEpochSecond() - 120, true);

            assertThat(riskFor(30, input)).isEqualTo("low");
        }

        @Test
        @DisplayName("above 30 is medium")
        void aboveThirtyIsMedium() {
            // 20 (missing UA) + 10 (simple email) + 5 (no Accept) = 35
            var input = new ContactSecurityScorer.Input(
                    "john123@gmail.com", "Springfield Elementary District",
                    null, NOW.getEpochSecond() - 120, false);

            assertThat(riskFor(35, input)).isEqualTo("medium");
        }

        @Test
        @DisplayName("above 60 is high")
        void aboveSixtyIsHigh() {
            // 20 (missing UA) + 25 (too fast) + 10 (simple email) + 20 (generic) = 75
            var input = new ContactSecurityScorer.Input(
                    "bot123@mail.com", "test",
                    null, NOW.getEpochSecond() - 1, true);

            assertThat(riskFor(75, input)).isEqualTo("high");
        }

        @Test
        @DisplayName("even a high-risk score does not reject — filtering is disabled")
        void highRiskStillAccepted() {
            var input = new ContactSecurityScorer.Input(
                    "bot123@mail.com", "test", null, NOW.getEpochSecond() - 1, true);

            // The scorer has no reject path at all: it returns a score and nothing
            // else. This test exists to pin that as deliberate (A31), so a future
            // change that starts rejecting is a visible decision.
            assertThat(score(input).riskLevel()).isEqualTo("high");
            assertThat(score(input)).isNotNull();
        }
    }

    @Nested
    @DisplayName("Column serialisation")
    class ColumnValue {

        @Test
        @DisplayName("the spam_score payload keeps the source's key order")
        void keyOrder() {
            var value = score(clean()).toColumnValue(NOW, "203.0.113.7", "Mozilla/5.0");

            assertThat(value.keySet()).containsExactly(
                    "total_score", "flags", "risk_level", "timestamp", "ip_address", "user_agent");
        }

        @Test
        @DisplayName("it carries the score, the flags and the request metadata")
        void contents() {
            var value = score(clean()).toColumnValue(NOW, "203.0.113.7", "Mozilla/5.0");

            assertThat(value.get("total_score")).isEqualTo(0);
            assertThat(value.get("risk_level")).isEqualTo("low");
            assertThat(value.get("ip_address")).isEqualTo("203.0.113.7");
        }
    }
}
