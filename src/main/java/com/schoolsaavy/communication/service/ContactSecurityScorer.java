package com.schoolsaavy.communication.service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Bot-likelihood scoring for public contact-form submissions — the arithmetic of
 * {@code ContactController::calculateSecurityScore()}, extracted as a pure
 * function.
 *
 * <p><b>Advisory only.</b> The source computes this, stores it in
 * {@code spam_score}, and then does nothing with it — the comment reads
 * "Disabled spam filtering - all submissions are treated as legitimate". No
 * threshold rejects anything. That is preserved: the score is recorded for a human
 * reviewing the admin queue, and never gates a submission.
 *
 * <p>Separated from the controller so the rules can be tested without an HTTP
 * request, and so the weights are readable in one place rather than interleaved
 * with request handling.
 *
 * <h2>Not to be confused with {@code ContactSubmission::calculateSpamScore()}</h2>
 * That model method implements a <em>different</em> set of rules with different
 * weights and different thresholds ({@code >40}/{@code >20} rather than
 * {@code >60}/{@code >30}). It is <b>dead code</b> — nothing in the source calls
 * it. Only the controller's version runs, so only the controller's version is
 * ported. Recorded as A31.
 */
public final class ContactSecurityScorer {

    /** {@code /^[a-z]+[0-9]+@[a-z]+\.(com|net|org)$/} — the source's pattern. */
    private static final Pattern SIMPLE_EMAIL =
            Pattern.compile("^[a-z]+[0-9]+@[a-z]+\\.(com|net|org)$");

    private static final List<String> SUSPICIOUS_SCHOOL_WORDS =
            List.of("test", "demo", "sample", "example", "school", "institute");

    private ContactSecurityScorer() {
    }

    /**
     * What the scorer looks at.
     *
     * @param submittedAtEpochSeconds the {@code timestamp} field the client echoes
     *                                back from {@code GET contact/form-token}
     * @param hasAcceptHeader         whether the request carried {@code Accept};
     *                                real browsers always do
     */
    public record Input(
            String email,
            String schoolName,
            String userAgent,
            long submittedAtEpochSeconds,
            boolean hasAcceptHeader
    ) {}

    /** Score, the reasons behind it, and the bucket it falls into. */
    public record Score(int totalScore, List<String> flags, String riskLevel) {

        /**
         * The {@code spam_score} JSON column's shape.
         *
         * <p>Insertion-ordered to match the PHP array literal, since the column is
         * read back and rendered in the admin queue.
         */
        public Map<String, Object> toColumnValue(Instant at, String ipAddress, String userAgent) {
            Map<String, Object> value = new LinkedHashMap<>();
            value.put("total_score", totalScore);
            value.put("flags", flags);
            value.put("risk_level", riskLevel);
            value.put("timestamp", at);
            value.put("ip_address", ipAddress);
            value.put("user_agent", userAgent);
            return value;
        }
    }

    /**
     * Scores a submission.
     *
     * <p>Weights and thresholds are the source's current values — several carry
     * "reduced from" comments there, showing they were tuned down after false
     * positives. They are reproduced as they stand, not as they were.
     *
     * @param now the current time, injected so the timing rules are testable
     */
    public static Score score(Input input, Instant now) {
        int score = 0;
        List<String> flags = new ArrayList<>();

        // --- user agent ------------------------------------------------------
        String userAgent = input.userAgent();
        if (userAgent == null || userAgent.isEmpty()) {
            score += 20;
            flags.add("Missing user agent");
        } else if (userAgent.length() < 20) {
            score += 10;
            flags.add("Short user agent");
        }

        // --- completion time -------------------------------------------------
        // A negative value means the client sent a timestamp in the future. The
        // source does not special-case it; it simply fails the `< 10` test and
        // scores as "too fast", which is the right conclusion anyway.
        long timeTaken = now.getEpochSecond() - input.submittedAtEpochSeconds();
        if (timeTaken < 10) {
            score += 25;
            flags.add("Too fast completion");
        } else if (timeTaken > 3600) {
            score += 10;
            flags.add("Very slow completion");
        }

        // --- email pattern ---------------------------------------------------
        // Matched case-sensitively, as PHP's preg_match does without /i. An
        // address with any uppercase therefore never matches — preserved, since
        // lowercasing here would flag submissions the source lets through.
        String email = input.email();
        if (email != null && SIMPLE_EMAIL.matcher(email).matches()) {
            score += 10;
            flags.add("Simple email pattern");
        }

        // --- school name -----------------------------------------------------
        String schoolName = input.schoolName() == null
                ? ""
                : input.schoolName().toLowerCase(Locale.ROOT);
        // Note both conditions: a generic word AND a name under 10 characters.
        // "Test Academy International" contains "test" but is long enough to pass.
        if (schoolName.length() < 10) {
            for (String word : SUSPICIOUS_SCHOOL_WORDS) {
                if (schoolName.contains(word)) {
                    score += 20;
                    flags.add("Generic school name");
                    break;
                }
            }
        }

        // --- browser headers -------------------------------------------------
        if (!input.hasAcceptHeader()) {
            // One required header, 5 points each — the source multiplies by the
            // missing count, which can only ever be 0 or 1.
            score += 5;
            flags.add("Missing 1 browser headers");
        }

        return new Score(score, flags, riskLevel(score));
    }

    /** {@code >60} high, {@code >30} medium, otherwise low. */
    private static String riskLevel(int score) {
        if (score > 60) {
            return "high";
        }
        return score > 30 ? "medium" : "low";
    }
}
