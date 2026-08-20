package com.schoolsaavy.platform.service;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.fasterxml.jackson.databind.JsonNode;
import com.schoolsaavy.common.tenancy.TenantContext;
import com.schoolsaavy.platform.domain.ActivityLog;
import com.schoolsaavy.platform.repository.ActivityLogRepository;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Read side of the audit trail — the counterpart of {@code ActivityLogController}'s
 * query methods. Writing is {@link ActivityLogger}'s job.
 */
@Service
public class ActivityLogQueryService {

    /** {@code $request->input('per_page', 50)} — note 50, not the usual 15. */
    public static final int DEFAULT_PER_PAGE = 50;

    /** Not in the source, which will happily page a million rows if asked. */
    private static final int MAX_PER_PAGE = 500;

    private final ActivityLogRepository repository;

    public ActivityLogQueryService(ActivityLogRepository repository) {
        this.repository = repository;
    }

    /** The filter set accepted by {@code GET /api/activity-logs}. */
    public record LogFilters(
            String module,
            String action,
            String severity,
            Long userId,
            LocalDate dateFrom,
            LocalDate dateTo,
            String search
    ) {}

    /** An audit entry as the API presents it. */
    @JsonPropertyOrder({"id", "school_id", "user_id", "user_type", "user_name",
            "action", "module", "description", "subject_type", "subject_id",
            "properties", "ip_address", "user_agent", "severity",
            "response_time_ms", "created_at", "updated_at"})
    public record ActivityLogResponse(
            @JsonProperty("id") Long id,
            @JsonProperty("school_id") Long schoolId,
            @JsonProperty("user_id") Long userId,
            @JsonProperty("user_type") String userType,
            @JsonProperty("user_name") String userName,
            @JsonProperty("action") String action,
            @JsonProperty("module") String module,
            @JsonProperty("description") String description,
            @JsonProperty("subject_type") String subjectType,
            @JsonProperty("subject_id") Long subjectId,
            @JsonProperty("properties") JsonNode properties,
            @JsonProperty("ip_address") String ipAddress,
            @JsonProperty("user_agent") String userAgent,
            @JsonProperty("severity") String severity,
            @JsonProperty("response_time_ms") Integer responseTimeMs,
            @JsonProperty("created_at") Instant createdAt,
            @JsonProperty("updated_at") Instant updatedAt
    ) {}

    /**
     * Filtered, paginated audit entries for the caller's school, newest first.
     *
     * <p>Composed as a {@link Specification} because the source applies an
     * arbitrary subset of seven optional filters.
     */
    @Transactional(readOnly = true)
    public Page<ActivityLogResponse> search(LogFilters filters, int page, int perPage) {
        Long schoolId = TenantContext.requireSchoolId();
        int size = Math.min(Math.max(perPage, 1), MAX_PER_PAGE);

        // ->latest() orders by created_at desc; id breaks ties so paging is stable
        // when several rows share a timestamp.
        Sort sort = Sort.by(Sort.Direction.DESC, "createdAt").and(Sort.by(Sort.Direction.DESC, "id"));

        return repository.findAll(specFor(schoolId, filters), PageRequest.of(page, size, sort))
                .map(this::toResponse);
    }

    /** {@code GET /api/activity-logs/my-activity} — the caller's own entries. */
    @Transactional(readOnly = true)
    public Page<ActivityLogResponse> myActivity(int page, int perPage) {
        Long userId = TenantContext.userId();
        int size = Math.min(Math.max(perPage, 1), MAX_PER_PAGE);

        return repository.findByUserIdOrderByCreatedAtDesc(userId, PageRequest.of(page, size))
                .map(this::toResponse);
    }

    /** {@code GET /api/activity-logs/entity} — everything touching one record. */
    @Transactional(readOnly = true)
    public List<ActivityLogResponse> entityActivity(String subjectType, Long subjectId) {
        return repository.findBySubjectTypeAndSubjectIdOrderByCreatedAtDesc(subjectType, subjectId)
                .stream()
                .map(this::toResponse)
                .toList();
    }

    /**
     * Entry counts grouped by action over a trailing window.
     *
     * @param days lookback in days
     */
    @Transactional(readOnly = true)
    public Map<String, Object> statistics(int days) {
        Long schoolId = TenantContext.requireSchoolId();
        Instant since = Instant.now().minusSeconds(Math.max(days, 1) * 86_400L);

        Map<String, Long> byAction = new LinkedHashMap<>();
        long total = 0;
        for (ActivityLogRepository.ActionCount row : repository.countByActionSince(schoolId, since)) {
            byAction.put(row.getAction(), row.getTotal());
            total += row.getTotal();
        }

        Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("total", total);
        stats.put("by_action", byAction);
        stats.put("period_days", days);
        return stats;
    }

    // -------------------------------------------------------------------------

    private static Specification<ActivityLog> specFor(Long schoolId, LogFilters f) {
        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("schoolId"), schoolId));

            if (hasText(f.module())) {
                predicates.add(cb.equal(root.get("module"), f.module()));
            }
            if (hasText(f.action())) {
                predicates.add(cb.equal(root.get("action"), f.action()));
            }
            if (hasText(f.severity())) {
                ActivityLog.Severity.parse(f.severity()).ifPresent(sev ->
                        predicates.add(cb.equal(root.get("severity"), sev)));
            }
            if (f.userId() != null) {
                predicates.add(cb.equal(root.get("userId"), f.userId()));
            }
            if (f.dateFrom() != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("createdAt"),
                        f.dateFrom().atStartOfDay().toInstant(ZoneOffset.UTC)));
            }
            if (f.dateTo() != null) {
                // The source appends ' 23:59:59', making date_to inclusive of the
                // whole day rather than cutting off at midnight.
                predicates.add(cb.lessThanOrEqualTo(root.get("createdAt"),
                        f.dateTo().atTime(LocalTime.of(23, 59, 59)).toInstant(ZoneOffset.UTC)));
            }
            if (hasText(f.search())) {
                String like = "%" + f.search().toLowerCase() + "%";
                predicates.add(cb.or(
                        cb.like(cb.lower(root.get("description")), like),
                        cb.like(cb.lower(root.get("userName")), like),
                        cb.like(cb.lower(root.get("module")), like)));
            }

            return cb.and(predicates.toArray(new Predicate[0]));
        };
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private ActivityLogResponse toResponse(ActivityLog log) {
        return new ActivityLogResponse(
                log.getId(),
                log.getSchoolId(),
                log.getUserId(),
                log.getUserType(),
                log.getUserName(),
                log.getAction(),
                log.getModule(),
                log.getDescription(),
                log.getSubjectType(),
                log.getSubjectId(),
                log.getProperties(),
                log.getIpAddress(),
                log.getUserAgent(),
                log.getSeverity() != null ? log.getSeverity().getValue() : null,
                log.getResponseTimeMs(),
                log.getCreatedAt(),
                log.getUpdatedAt());
    }
}
