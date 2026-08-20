package com.schoolsaavy.academics.service;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.fasterxml.jackson.databind.JsonNode;
import com.schoolsaavy.academics.domain.AcademicYear;
import com.schoolsaavy.academics.repository.AcademicYearRepository;
import com.schoolsaavy.common.exception.ApiExceptions;
import com.schoolsaavy.common.tenancy.TenantContext;
import com.schoolsaavy.identity.domain.School;
import com.schoolsaavy.identity.repository.SchoolRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;

/**
 * The academic-year lifecycle — counterpart of {@code App\Services\AcademicYearService}
 * plus the helper methods on the {@code AcademicYear} model.
 *
 * <h2>Two independent flags</h2>
 * {@code is_current} and {@code status} are separate columns and move
 * independently. A year can be flagged current while sitting in
 * {@code promotion_period}, in which case {@code InjectSchoolData}'s
 * {@code current()->active()} lookup matches nothing and requests run with a null
 * academic year. Preserved — see {@code AcademicYearRepository}.
 */
@Service
public class AcademicYearService {

    /** Statuses from which a promotion period may be opened. */
    private static final List<AcademicYear.Status> PROMOTION_STARTABLE =
            List.of(AcademicYear.Status.ACTIVE, AcademicYear.Status.PROMOTION_PERIOD);

    private final AcademicYearRepository repository;
    private final SchoolRepository schoolRepository;

    public AcademicYearService(AcademicYearRepository repository,
                               SchoolRepository schoolRepository) {
        this.repository = repository;
        this.schoolRepository = schoolRepository;
    }

    /** An academic year as the API presents it, plus the derived promotion fields. */
    @JsonPropertyOrder({"id", "school_id", "year_label", "display_name", "start_date",
            "end_date", "is_current", "status", "promotion_start_date",
            "promotion_end_date", "settings", "is_promotion_period",
            "can_start_promotion", "promotion_days_remaining",
            "created_at", "updated_at"})
    public record AcademicYearResponse(
            @JsonProperty("id") Long id,
            @JsonProperty("school_id") Long schoolId,
            @JsonProperty("year_label") String yearLabel,
            @JsonProperty("display_name") String displayName,
            @JsonProperty("start_date") LocalDate startDate,
            @JsonProperty("end_date") LocalDate endDate,
            @JsonProperty("is_current") boolean current,
            @JsonProperty("status") String status,
            @JsonProperty("promotion_start_date") LocalDate promotionStartDate,
            @JsonProperty("promotion_end_date") LocalDate promotionEndDate,
            @JsonProperty("settings") JsonNode settings,
            @JsonProperty("is_promotion_period") boolean promotionPeriod,
            @JsonProperty("can_start_promotion") boolean canStartPromotion,
            @JsonProperty("promotion_days_remaining") Long promotionDaysRemaining,
            @JsonProperty("created_at") Instant createdAt,
            @JsonProperty("updated_at") Instant updatedAt
    ) {}

    /** Fields accepted when creating or updating a year. */
    public record AcademicYearInput(
            String yearLabel,
            String displayName,
            LocalDate startDate,
            LocalDate endDate,
            LocalDate promotionStartDate,
            LocalDate promotionEndDate,
            Boolean current,
            String status,
            JsonNode settings
    ) {}

    @Transactional(readOnly = true)
    public Page<AcademicYearResponse> list(int page, int perPage) {
        Long schoolId = TenantContext.requireSchoolId();
        Sort sort = Sort.by(Sort.Direction.DESC, "startDate");
        return repository.findBySchoolId(schoolId, PageRequest.of(page, perPage, sort))
                .map(this::toResponse);
    }

    @Transactional(readOnly = true)
    public AcademicYearResponse get(Long id) {
        return toResponse(loadForSchool(id));
    }

    /**
     * The school's current year, or empty.
     *
     * <p>Note this filters on {@code is_current} <em>only</em> — unlike the tenant
     * resolver, which also requires {@code status = 'active'}.
     */
    @Transactional(readOnly = true)
    public Optional<AcademicYearResponse> getCurrent() {
        Long schoolId = TenantContext.requireSchoolId();
        return repository.findBySchoolIdOrderByStartDateDesc(schoolId).stream()
                .filter(AcademicYear::isCurrent)
                .findFirst()
                .map(this::toResponse);
    }

    /**
     * Creates a year.
     *
     * <p>Flagging it current clears the flag on every other year for the school
     * first, so at most one is ever current.
     */
    @Transactional
    public AcademicYearResponse create(AcademicYearInput input) {
        Long schoolId = TenantContext.requireSchoolId();
        School school = schoolRepository.findById(schoolId)
                .orElseThrow(() -> new ApiExceptions.ResourceNotFound("School not found"));

        if (repository.existsBySchoolIdAndYearLabel(schoolId, input.yearLabel())) {
            throw new ApiExceptions.BusinessRule(
                    "Academic year " + input.yearLabel() + " already exists");
        }

        boolean makeCurrent = Boolean.TRUE.equals(input.current());
        if (makeCurrent) {
            repository.clearCurrentFlag(schoolId);
        }

        AcademicYear year = new AcademicYear();
        year.setSchool(school);
        year.setYearLabel(input.yearLabel());
        year.setDisplayName(input.displayName() != null
                ? input.displayName()
                : defaultDisplayName(input.yearLabel()));
        year.setStartDate(input.startDate());
        year.setEndDate(input.endDate());
        year.setPromotionStartDate(input.promotionStartDate());
        year.setPromotionEndDate(input.promotionEndDate());
        year.setCurrent(makeCurrent);
        year.setStatus(input.status() != null
                ? AcademicYear.Status.fromValue(input.status())
                : AcademicYear.Status.UPCOMING);
        year.setSettings(input.settings());

        return toResponse(repository.save(year));
    }

    /** Partial update; only fields present in the input are applied. */
    @Transactional
    public AcademicYearResponse update(Long id, AcademicYearInput input) {
        AcademicYear year = loadForSchool(id);

        if (input.yearLabel() != null && !input.yearLabel().equals(year.getYearLabel())) {
            if (repository.existsBySchoolIdAndYearLabel(year.getSchool().getId(), input.yearLabel())) {
                throw new ApiExceptions.BusinessRule(
                        "Academic year " + input.yearLabel() + " already exists");
            }
            year.setYearLabel(input.yearLabel());
        }
        if (input.displayName() != null) {
            year.setDisplayName(input.displayName());
        }
        if (input.startDate() != null) {
            year.setStartDate(input.startDate());
        }
        if (input.endDate() != null) {
            year.setEndDate(input.endDate());
        }
        if (input.promotionStartDate() != null) {
            year.setPromotionStartDate(input.promotionStartDate());
        }
        if (input.promotionEndDate() != null) {
            year.setPromotionEndDate(input.promotionEndDate());
        }
        if (input.status() != null) {
            year.setStatus(AcademicYear.Status.fromValue(input.status()));
        }
        if (input.settings() != null) {
            year.setSettings(input.settings());
        }
        if (Boolean.TRUE.equals(input.current())) {
            repository.clearCurrentFlag(year.getSchool().getId());
            year.setCurrent(true);
        }

        return toResponse(repository.save(year));
    }

    /** Soft-deletes a year ({@code SoftDeletes} on the model). */
    @Transactional
    public void delete(Long id) {
        repository.delete(loadForSchool(id));
    }

    /**
     * Marks a year current, clearing the flag on all others.
     *
     * <p>The source performs no status check here — a {@code completed} year can be
     * made current again. Preserved.
     */
    @Transactional
    public AcademicYearResponse setCurrent(Long id) {
        AcademicYear year = loadForSchool(id);
        repository.clearCurrentFlag(year.getSchool().getId());
        year.setCurrent(true);
        return toResponse(repository.save(year));
    }

    /**
     * Opens the promotion period.
     *
     * <p>Requires {@code canStartPromotion()}: a {@code promotion_start_date} that
     * has already arrived, and a status of {@code active} or {@code promotion_period}.
     */
    @Transactional
    public AcademicYearResponse startPromotionPeriod(Long id) {
        AcademicYear year = loadForSchool(id);

        if (!canStartPromotion(year, LocalDate.now())) {
            throw new ApiExceptions.BusinessRule(
                    "Promotion period cannot be started for this academic year");
        }

        year.setStatus(AcademicYear.Status.PROMOTION_PERIOD);
        return toResponse(repository.save(year));
    }

    /** Closes a year, refusing while any student promotion is still pending. */
    @Transactional
    public AcademicYearResponse complete(Long id) {
        AcademicYear year = loadForSchool(id);

        if (repository.countPendingPromotions(year.getId()) > 0) {
            throw new ApiExceptions.BusinessRule(
                    "Academic year cannot be completed. There are pending promotions.");
        }

        year.setStatus(AcademicYear.Status.COMPLETED);
        return toResponse(repository.save(year));
    }

    /**
     * Suggests the following year's label and dates — a preview, not a create.
     *
     * <p>{@code GET .../generate-next} returns the proposal; the client then POSTs it.
     */
    @Transactional(readOnly = true)
    public AcademicYearInput generateNext(Long id) {
        AcademicYear year = loadForSchool(id);

        String nextLabel = nextYearLabel(year.getYearLabel());
        if (nextLabel == null) {
            throw new ApiExceptions.BusinessRule(
                    "Cannot derive the next label from '" + year.getYearLabel() + "'");
        }

        return new AcademicYearInput(
                nextLabel,
                defaultDisplayName(nextLabel),
                year.getStartDate() == null ? null : year.getStartDate().plusYears(1),
                year.getEndDate() == null ? null : year.getEndDate().plusYears(1),
                year.getPromotionStartDate() == null ? null : year.getPromotionStartDate().plusYears(1),
                year.getPromotionEndDate() == null ? null : year.getPromotionEndDate().plusYears(1),
                false,
                AcademicYear.Status.UPCOMING.getValue(),
                null);
    }

    // -------------------------------------------------------------------------
    // Derived values — the model's helper methods
    // -------------------------------------------------------------------------

    /**
     * {@code isPromotionPeriod()} — true when the status says so <em>or</em> today
     * falls inside the configured window, which means a year can read as "in
     * promotion" without its status having been advanced.
     */
    static boolean isPromotionPeriod(AcademicYear year, LocalDate today) {
        if (year.getStatus() == AcademicYear.Status.PROMOTION_PERIOD) {
            return true;
        }
        LocalDate from = year.getPromotionStartDate();
        LocalDate to = year.getPromotionEndDate();
        // Carbon's between() is inclusive at both ends.
        return from != null && to != null && !today.isBefore(from) && !today.isAfter(to);
    }

    static boolean canStartPromotion(AcademicYear year, LocalDate today) {
        return year.getPromotionStartDate() != null
                && !today.isBefore(year.getPromotionStartDate())
                && PROMOTION_STARTABLE.contains(year.getStatus());
    }

    /** {@code getPromotionDaysRemaining()} — null when no end date, 0 once past it. */
    static Long promotionDaysRemaining(AcademicYear year, LocalDate today) {
        LocalDate end = year.getPromotionEndDate();
        if (end == null) {
            return null;
        }
        return today.isBefore(end) ? ChronoUnit.DAYS.between(today, end) : 0L;
    }

    /**
     * {@code getNextAcademicYearLabel()} — {@code "2024-25"} becomes {@code "2025-26"}.
     *
     * <p>The source hard-codes the {@code "20"} century prefix when widening the
     * two-digit suffix, so it will misbehave in 2100. Reproduced as-is; returns
     * null for a label that is not two dash-separated parts.
     */
    static String nextYearLabel(String label) {
        if (label == null) {
            return null;
        }
        String[] parts = label.split("-");
        if (parts.length != 2) {
            return null;
        }
        try {
            int startYear = Integer.parseInt(parts[0].trim());
            int endYear = Integer.parseInt("20" + parts[1].trim());
            int nextEnd = endYear + 1;
            return (startYear + 1) + "-" + String.valueOf(nextEnd).substring(2);
        } catch (NumberFormatException | StringIndexOutOfBoundsException e) {
            return null;
        }
    }

    /**
     * {@code 'Academic Year ' . str_replace('-', '-20', $label)} —
     * {@code "2024-25"} becomes {@code "Academic Year 2024-2025"}.
     */
    static String defaultDisplayName(String yearLabel) {
        return "Academic Year " + yearLabel.replace("-", "-20");
    }

    // -------------------------------------------------------------------------

    private AcademicYear loadForSchool(Long id) {
        Long schoolId = TenantContext.requireSchoolId();
        AcademicYear year = repository.findById(id)
                .orElseThrow(() -> new ApiExceptions.ResourceNotFound(
                        "App\\Models\\AcademicYear", id));

        // The source relies on forSchool() being applied before findOrFail; the
        // explicit check here makes the tenant boundary impossible to omit.
        if (!year.getSchool().getId().equals(schoolId)) {
            throw new ApiExceptions.ResourceNotFound("App\\Models\\AcademicYear", id);
        }
        return year;
    }

    private AcademicYearResponse toResponse(AcademicYear year) {
        LocalDate today = LocalDate.now();
        return new AcademicYearResponse(
                year.getId(),
                year.getSchool().getId(),
                year.getYearLabel(),
                year.getDisplayName(),
                year.getStartDate(),
                year.getEndDate(),
                year.isCurrent(),
                year.getStatus() != null ? year.getStatus().getValue() : null,
                year.getPromotionStartDate(),
                year.getPromotionEndDate(),
                year.getSettings(),
                isPromotionPeriod(year, today),
                canStartPromotion(year, today),
                promotionDaysRemaining(year, today),
                year.getCreatedAt(),
                year.getUpdatedAt());
    }
}
