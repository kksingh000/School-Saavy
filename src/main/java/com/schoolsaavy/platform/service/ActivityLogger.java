package com.schoolsaavy.platform.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.schoolsaavy.common.security.AuthenticatedUser;
import com.schoolsaavy.common.security.ClientIp;
import com.schoolsaavy.common.tenancy.TenantContext;
import com.schoolsaavy.platform.domain.ActivityLog;
import com.schoolsaavy.platform.repository.ActivityLogRepository;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Writes audit entries — the counterpart of {@code App\Services\ActivityLogger},
 * which the source calls both from the {@code track.activity} middleware and
 * directly from services.
 *
 * <h2>Auditing must never break the audited operation</h2>
 * Two safeguards, neither of which the source has:
 * <ul>
 *   <li>{@code REQUIRES_NEW} — the log is written in its own transaction, so a
 *       failure to audit cannot roll back the business change that triggered it,
 *       and vice versa;</li>
 *   <li>every write is wrapped in a catch-all that logs and swallows. An audit
 *       table that is full, locked or missing a column must not turn a successful
 *       {@code POST} into a 500.</li>
 * </ul>
 *
 * <p>The middleware path is {@code @Async} so audit writes stay off the request
 * thread. The principal and IP are therefore captured <em>before</em> handing off —
 * {@link SecurityContextHolder} and the request object are not valid on the async
 * thread.
 */
@Service
public class ActivityLogger {

    private static final Logger log = LoggerFactory.getLogger(ActivityLogger.class);

    private final ActivityLogRepository repository;
    private final ObjectMapper objectMapper;

    public ActivityLogger(ActivityLogRepository repository, ObjectMapper objectMapper) {
        this.repository = repository;
        this.objectMapper = objectMapper;
    }

    /**
     * Records a state-changing HTTP request, mirroring the middleware's payload.
     *
     * <p>Called from {@code afterCompletion}, so the caller's context is read here
     * — synchronously — and only the resolved values cross the async boundary.
     */
    public void logRequest(String action, String module, String description,
                           String method, String path, int statusCode,
                           Integer responseTimeMs, HttpServletRequest request) {

        AuthenticatedUser principal = currentPrincipal();
        if (principal == null) {
            // The middleware only logs "if ($request->user())".
            return;
        }

        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("method", method);
        properties.put("path", path);
        properties.put("status_code", statusCode);
        properties.put("response_time_ms", responseTimeMs);

        Snapshot snapshot = new Snapshot(
                principal.schoolId(),
                principal.userId(),
                principal.userType() != null ? principal.userType().getValue() : null,
                principal.name(),
                ClientIp.resolve(request),
                request.getHeader("User-Agent"));

        writeAsync(snapshot, action, module, description, null, null,
                properties, ActivityLog.Severity.INFO, responseTimeMs);
    }

    /**
     * Records a domain event from a service, e.g. publishing assessment results.
     *
     * <p>Synchronous: callers are already inside a transaction and generally want
     * the entry durable before they return.
     */
    public void log(String action, String module, String description,
                    String subjectType, Long subjectId, Map<String, Object> properties) {
        AuthenticatedUser principal = currentPrincipal();

        Snapshot snapshot = new Snapshot(
                principal != null ? principal.schoolId() : TenantContext.schoolId(),
                principal != null ? principal.userId() : TenantContext.userId(),
                principal != null && principal.userType() != null
                        ? principal.userType().getValue() : null,
                principal != null ? principal.name() : null,
                null,
                null);

        write(snapshot, action, module, description, subjectType, subjectId,
                properties, ActivityLog.Severity.INFO, null);
    }

    @Async
    public void writeAsync(Snapshot snapshot, String action, String module, String description,
                           String subjectType, Long subjectId, Map<String, Object> properties,
                           ActivityLog.Severity severity, Integer responseTimeMs) {
        write(snapshot, action, module, description, subjectType, subjectId,
                properties, severity, responseTimeMs);
    }

    /**
     * The single write path.
     *
     * <p>{@code REQUIRES_NEW} isolates the audit row from the caller's transaction;
     * the catch-all guarantees auditing cannot surface as a request failure.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void write(Snapshot snapshot, String action, String module, String description,
                      String subjectType, Long subjectId, Map<String, Object> properties,
                      ActivityLog.Severity severity, Integer responseTimeMs) {
        try {
            ActivityLog entry = ActivityLogFactory.create(
                    snapshot, action, module, description, subjectType, subjectId,
                    properties == null ? null : objectMapper.valueToTree(properties),
                    severity, responseTimeMs);
            repository.save(entry);
        } catch (RuntimeException e) {
            log.warn("Failed to write activity log [{} {}]: {}", action, module, e.getMessage());
        }
    }

    private static AuthenticatedUser currentPrincipal() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof AuthenticatedUser user) {
            return user;
        }
        return null;
    }

    /**
     * Caller context captured on the request thread, safe to pass to an async
     * writer.
     */
    public record Snapshot(
            Long schoolId,
            Long userId,
            String userType,
            String userName,
            String ipAddress,
            String userAgent
    ) {}
}
