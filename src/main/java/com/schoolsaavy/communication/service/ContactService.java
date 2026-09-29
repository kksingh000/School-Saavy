package com.schoolsaavy.communication.service;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.schoolsaavy.common.exception.ApiExceptions;
import com.schoolsaavy.communication.domain.ContactStatus;
import com.schoolsaavy.communication.domain.ContactSubmission;
import com.schoolsaavy.communication.domain.ContactUserRole;
import com.schoolsaavy.communication.repository.ContactSubmissionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The public marketing contact form, and the admin queue behind it.
 *
 * <p>Not tenant-scoped — see {@link ContactSubmission}. The submitter has no
 * account.
 *
 * <h2>The form token</h2>
 * {@code GET contact/form-token} issues a token the client must echo back on
 * submit. The source builds it as {@code md5(app_key + timestamp + ip)} and stores
 * it in the cache for an hour; submission checks the cache and deletes it on use.
 *
 * <p>Two changes, neither of which alters the contract:
 * <ul>
 *   <li><b>SHA-256 instead of MD5.</b> The token is a one-time anti-bot nonce, not
 *       a secret, but MD5 has no place in new code and the client treats the value
 *       as opaque.</li>
 *   <li><b>The application key is never part of the digest input we log or
 *       return.</b> It was only ever used as a salt, which a random nonce does
 *       better.</li>
 * </ul>
 */
@Service
public class ContactService {

    private static final Logger log = LoggerFactory.getLogger(ContactService.class);

    private static final Duration TOKEN_TTL = Duration.ofHours(1);
    private static final String TOKEN_PREFIX = "contact_token:";

    private final ContactSubmissionRepository repository;
    private final ContactMailer mailer;

    /**
     * A65: resolved lazily so the application starts without Redis.
     *
     * <p>The form token lives in Redis, so without it the anti-bot check cannot
     * run. See {@link #requireRedis()} for why that refuses rather than waves
     * submissions through.
     */
    private final ObjectProvider<StringRedisTemplate> redisProvider;

    public ContactService(ContactSubmissionRepository repository,
                          ObjectProvider<StringRedisTemplate> redisProvider,
                          ContactMailer mailer) {
        this.repository = repository;
        this.redisProvider = redisProvider;
        this.mailer = mailer;
    }

    /**
     * The token store, or a failure if it is not configured.
     *
     * <p><b>Deliberately fails closed.</b> Without Redis the single-use form
     * token cannot be issued or verified, and the choice is between accepting
     * unverified submissions — which turns the public contact form into an open
     * relay for whatever a bot wants to post — and refusing them. Refusing is
     * loud and fixable; the alternative is silent and fills the table.
     */
    private StringRedisTemplate requireRedis() {
        StringRedisTemplate redis = redisProvider.getIfAvailable();

        if (redis == null) {
            log.error("Contact form unavailable: Redis is not configured, so the "
                    + "single-use form token cannot be issued or verified.");
            throw new ApiExceptions.IntegrationFailure(
                    "Redis", "the contact form token store is not configured", null);
        }
        return redis;
    }

    @JsonPropertyOrder({"id", "full_name", "email", "school_name", "user_role",
            "total_students", "message", "status", "contacted_at", "notes",
            "created_at", "updated_at"})
    public record SubmissionResponse(
            @JsonProperty("id") Long id,
            @JsonProperty("full_name") String fullName,
            @JsonProperty("email") String email,
            @JsonProperty("school_name") String schoolName,
            @JsonProperty("user_role") String userRole,
            @JsonProperty("total_students") String totalStudents,
            @JsonProperty("message") String message,
            @JsonProperty("status") String status,
            @JsonProperty("contacted_at") LocalDateTime contactedAt,
            @JsonProperty("notes") String notes,
            @JsonProperty("created_at") Instant createdAt,
            @JsonProperty("updated_at") Instant updatedAt
    ) {}

    public record FormToken(String token, long timestamp, Instant expiresAt) {}

    public record SubmitInput(
            String fullName, String email, String schoolName, String userRole,
            String totalStudents, String message,
            String formToken, Long timestamp,
            String honeypotWebsite, String honeypotPhone,
            String ipAddress, String userAgent, boolean hasAcceptHeader
    ) {}

    // --- the public form -----------------------------------------------------

    /**
     * Issues a single-use form token.
     *
     * <p>Keyed by the token itself so submission can look it up without trusting
     * anything else the client sends.
     */
    public FormToken issueToken(String ipAddress) {
        long timestamp = Instant.now().getEpochSecond();
        String token = digest(timestamp + "|" + ipAddress + "|" + java.util.UUID.randomUUID());

        requireRedis().opsForValue().set(
                TOKEN_PREFIX + token, String.valueOf(timestamp), TOKEN_TTL);

        return new FormToken(token, timestamp, Instant.now().plus(TOKEN_TTL));
    }

    /**
     * Accepts a submission.
     *
     * <p>The three bot checks are the source's {@code passesSecurityChecks()}, and
     * all three <b>reject</b> — unlike the advisory score, which never does:
     * <ol>
     *   <li>either honeypot field filled;</li>
     *   <li>submitted less than one second after the token was issued;</li>
     *   <li>an unknown or expired form token.</li>
     * </ol>
     *
     * <p>The token is consumed on success, so a replay fails check 3.
     */
    @Transactional
    public SubmissionResponse submit(SubmitInput input) {
        if (notEmpty(input.honeypotWebsite()) || notEmpty(input.honeypotPhone())) {
            log.warn("Contact form honeypot triggered from {}", input.ipAddress());
            throw securityFailure();
        }

        long submittedAt = input.timestamp() == null ? 0L : input.timestamp();
        if (Instant.now().getEpochSecond() - submittedAt < 1) {
            log.warn("Contact form submitted too quickly from {}", input.ipAddress());
            throw securityFailure();
        }

        String tokenKey = TOKEN_PREFIX + input.formToken();
        StringRedisTemplate redis = requireRedis();

        if (input.formToken() == null || Boolean.FALSE.equals(redis.hasKey(tokenKey))) {
            log.warn("Contact form token missing or expired from {}", input.ipAddress());
            throw securityFailure();
        }

        ContactSubmission submission = new ContactSubmission();
        submission.setFullName(input.fullName());
        submission.setEmail(input.email());
        submission.setSchoolName(input.schoolName());
        submission.setUserRole(ContactUserRole.fromValue(input.userRole()));
        submission.setTotalStudents(input.totalStudents());
        submission.setMessage(input.message());
        submission.setIpAddress(input.ipAddress());
        submission.setUserAgent(input.userAgent());
        submission.setStatus(ContactStatus.PENDING);

        // Advisory only — recorded for a human, never used to reject. See A31.
        var score = ContactSecurityScorer.score(
                new ContactSecurityScorer.Input(
                        input.email(), input.schoolName(), input.userAgent(),
                        submittedAt, input.hasAcceptHeader()),
                Instant.now());
        submission.setSpamScore(
                score.toColumnValue(Instant.now(), input.ipAddress(), input.userAgent()));

        ContactSubmission saved = repository.save(submission);

        // Single-use: consumed only once the submission is safely persisted.
        redis.delete(tokenKey);

        log.info("Contact submission {} received from {} (risk {})",
                saved.getId(), input.email(), score.riskLevel());

        // Asynchronous and failure-swallowing: the submission is stored, and a mail
        // outage must not turn a successful enquiry into an error page.
        mailer.onSubmission(saved);

        return toResponse(saved);
    }

    /**
     * The refusal the source returns for a failed bot check: HTTP 422 with a
     * deliberately vague message, so a bot learns nothing about which check it
     * tripped.
     */
    private static ApiExceptions.Validation securityFailure() {
        return ApiExceptions.Validation.of(
                "form_token", "Security validation failed. Please try again.");
    }

    // --- the admin queue -----------------------------------------------------

    @Transactional(readOnly = true)
    public Page<SubmissionResponse> list(String status, Instant from, Instant to,
                                         String search, int page, int perPage) {
        return repository.search(
                        status == null ? null : ContactStatus.fromValue(status),
                        from, to,
                        search == null || search.isBlank() ? null : "%" + search.toLowerCase() + "%",
                        PageRequest.of(page, perPage))
                .map(ContactService::toResponse);
    }

    /**
     * Updates an enquiry's pipeline status.
     *
     * <p>{@code notes} is overwritten with whatever was sent, including null —
     * matching the source, which passes {@code $request->notes} straight into the
     * update whether or not the key was present. A caller changing only the status
     * therefore clears the notes, which is worth knowing before relying on it.
     */
    @Transactional
    public SubmissionResponse updateStatus(Long id, String status, String notes) {
        ContactSubmission submission = repository.findById(id)
                .orElseThrow(() -> new ApiExceptions.ResourceNotFound(
                        "App\\Models\\ContactSubmission", id));

        submission.transitionTo(ContactStatus.fromValue(status));
        submission.setNotes(notes);

        return toResponse(repository.save(submission));
    }

    /** Counts per pipeline status, for the admin dashboard. */
    @Transactional(readOnly = true)
    public Map<String, Object> statistics() {
        Map<String, Object> counts = new LinkedHashMap<>();
        for (ContactStatus status : ContactStatus.values()) {
            counts.put(status.getValue(), 0L);
        }
        repository.countByStatus().forEach(row -> counts.put(row.getStatus().getValue(), row.getTotal()));

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("total", counts.values().stream().mapToLong(v -> (Long) v).sum());
        payload.put("by_status", counts);
        return payload;
    }

    // --- helpers -------------------------------------------------------------

    private static boolean notEmpty(String value) {
        return value != null && !value.isBlank();
    }

    private static String digest(String input) {
        try {
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(sha.digest(input.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            // SHA-256 is mandatory in every JRE; this cannot happen.
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static SubmissionResponse toResponse(ContactSubmission s) {
        // Deliberately omits ip_address, user_agent and spam_score: they are
        // operational metadata about the submitter, and the admin list does not
        // need to carry them to every browser that opens the queue.
        return new SubmissionResponse(
                s.getId(), s.getFullName(), s.getEmail(), s.getSchoolName(),
                s.getUserRole() == null ? null : s.getUserRole().getValue(),
                s.getTotalStudents(), s.getMessage(),
                s.getStatus() == null ? null : s.getStatus().getValue(),
                s.getContactedAt(), s.getNotes(),
                s.getCreatedAt(), s.getUpdatedAt());
    }
}
