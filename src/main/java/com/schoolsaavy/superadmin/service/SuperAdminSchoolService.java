package com.schoolsaavy.superadmin.service;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.schoolsaavy.common.exception.ApiExceptions;
import com.schoolsaavy.identity.domain.School;
import com.schoolsaavy.identity.repository.SchoolRepository;
import com.schoolsaavy.platform.domain.Module;
import com.schoolsaavy.platform.domain.SchoolModule;
import com.schoolsaavy.platform.repository.ModuleRepository;
import com.schoolsaavy.platform.repository.SchoolModuleRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Platform-level school and subscription management.
 *
 * <p>The only service in the application that operates <b>across</b> tenants, so
 * it deliberately does not consult {@code TenantContext} — a super-admin has no
 * school of their own. Every method here is reachable only behind
 * {@code hasRole('SUPER_ADMIN')}.
 *
 * <h2>Deactivate, don't delete</h2>
 * {@code destroy()} in the source soft-deletes the school. Preserved: a school's
 * rows — students, fees, attendance, years of records — are referenced by
 * everything, and hard-deleting one would cascade through the entire database.
 */
@Service
public class SuperAdminSchoolService {

    private static final Logger log = LoggerFactory.getLogger(SuperAdminSchoolService.class);

    private final SchoolRepository schools;
    private final ModuleRepository modules;
    private final SchoolModuleRepository schoolModules;

    public SuperAdminSchoolService(SchoolRepository schools,
                                   ModuleRepository modules,
                                   SchoolModuleRepository schoolModules) {
        this.schools = schools;
        this.modules = modules;
        this.schoolModules = schoolModules;
    }

    @JsonPropertyOrder({"id", "name", "code", "email", "phone", "address", "status",
            "active_modules", "created_at", "updated_at"})
    public record SchoolResponse(
            @JsonProperty("id") Long id,
            @JsonProperty("name") String name,
            @JsonProperty("code") String code,
            @JsonProperty("email") String email,
            @JsonProperty("phone") String phone,
            @JsonProperty("address") String address,
            @JsonProperty("status") String status,
            @JsonProperty("active_modules") long activeModules,
            @JsonProperty("created_at") Instant createdAt,
            @JsonProperty("updated_at") Instant updatedAt
    ) {}

    @JsonPropertyOrder({"id", "module_id", "slug", "name", "status", "expires_at",
            "is_expired", "created_at"})
    public record SchoolModuleResponse(
            @JsonProperty("id") Long id,
            @JsonProperty("module_id") Long moduleId,
            @JsonProperty("slug") String slug,
            @JsonProperty("name") String name,
            @JsonProperty("status") String status,
            @JsonProperty("expires_at") java.time.LocalDate expiresAt,
            @JsonProperty("is_expired") boolean expired,
            @JsonProperty("created_at") Instant createdAt
    ) {}

    public record SchoolInput(String name, String code, String email, String phone,
                              String address, String status) {}

    // --- schools -------------------------------------------------------------

    @Transactional(readOnly = true)
    public Page<SchoolResponse> list(String search, String status, int page, int perPage) {
        // The column is a boolean; the API speaks active/inactive.
        Boolean activeFilter = status == null || status.isBlank()
                ? null
                : "active".equalsIgnoreCase(status);

        return schools.searchForSuperAdmin(
                        search == null || search.isBlank() ? null : "%" + search.toLowerCase() + "%",
                        activeFilter,
                        PageRequest.of(page, perPage))
                .map(this::toResponse);
    }

    @Transactional(readOnly = true)
    public SchoolResponse get(Long id) {
        return toResponse(load(id));
    }

    @Transactional
    public SchoolResponse create(SchoolInput input) {
        if (input.code() != null && schools.findByCode(input.code()).isPresent()) {
            throw ApiExceptions.Validation.of("code", "The code has already been taken.");
        }

        School school = new School();
        apply(school, input);
        return toResponse(schools.save(school));
    }

    @Transactional
    public SchoolResponse update(Long id, SchoolInput input) {
        School school = load(id);

        if (input.code() != null && !input.code().equals(school.getCode())
                && schools.findByCode(input.code()).isPresent()) {
            throw ApiExceptions.Validation.of("code", "The code has already been taken.");
        }

        apply(school, input);
        return toResponse(schools.save(school));
    }

    /**
     * Flips a school between active and inactive.
     *
     * <p>Deactivating locks every user of that school out at the
     * {@code SchoolStatusInterceptor}, which is the intended effect — a school that
     * has not paid stops working, without any of its data being touched.
     */
    @Transactional
    public SchoolResponse toggleStatus(Long id) {
        School school = load(id);

        boolean nowActive = !school.isActive();
        school.setActive(nowActive);
        log.info("School {} is now {}", id, nowActive ? "active" : "inactive");

        return toResponse(schools.save(school));
    }

    /**
     * Soft-deletes a school.
     *
     * <p>Never a hard delete: students, fees, attendance and years of records all
     * hang off this row, and removing it would cascade through the database.
     */
    @Transactional
    public void deactivate(Long id) {
        School school = load(id);
        school.setDeletedAt(Instant.now());
        school.setActive(false);
        schools.save(school);

        log.info("School {} soft-deleted", id);
    }

    // --- modules -------------------------------------------------------------

    /** The whole catalogue, active and "coming soon" alike. */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> availableModules() {
        return modules.findAllByOrderBySortOrderAscNameAsc().stream()
                .map(module -> {
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("id", module.getId());
                    item.put("name", module.getName());
                    item.put("slug", module.getSlug());
                    item.put("description", module.getDescription());
                    item.put("monthly_price", module.getMonthlyPrice());
                    item.put("yearly_price", module.getYearlyPrice());
                    item.put("is_active", module.isActive());
                    item.put("sort_order", module.getSortOrder());
                    return item;
                })
                .toList();
    }

    @Transactional(readOnly = true)
    public List<SchoolModuleResponse> schoolModules(Long schoolId) {
        load(schoolId);
        return schoolModules.findBySchoolId(schoolId).stream()
                .map(SuperAdminSchoolService::toResponse)
                .toList();
    }

    /**
     * Subscribes a school to modules.
     *
     * <p>An upsert per module: re-assigning one a school already holds reactivates
     * it rather than failing on the unique key, which is what an operator restoring
     * a lapsed subscription expects.
     *
     * @param expiresAt optional expiry. Note A18: nothing enforces it at access
     *                  time, so it is recorded rather than acted upon.
     */
    @Transactional
    public List<SchoolModuleResponse> assignModules(Long schoolId, List<Long> moduleIds,
                                                    java.time.LocalDate expiresAt) {
        School school = load(schoolId);

        if (moduleIds == null || moduleIds.isEmpty()) {
            throw ApiExceptions.Validation.of("module_ids", "The module ids field is required.");
        }

        List<SchoolModuleResponse> assigned = new ArrayList<>(moduleIds.size());

        for (Long moduleId : moduleIds) {
            Module module = modules.findById(moduleId)
                    .orElseThrow(() -> ApiExceptions.Validation.of(
                            "module_ids", "Module " + moduleId + " does not exist."));

            SchoolModule subscription = schoolModules
                    .findBySchoolIdAndModuleId(schoolId, moduleId)
                    .orElseGet(() -> {
                        SchoolModule fresh = new SchoolModule();
                        fresh.setSchool(school);
                        fresh.setModule(module);
                        return fresh;
                    });

            subscription.setStatus(SchoolModule.Status.ACTIVE);
            subscription.setExpiresAt(expiresAt);

            assigned.add(toResponse(schoolModules.save(subscription)));
        }

        log.info("Assigned {} module(s) to school {}", assigned.size(), schoolId);
        return assigned;
    }

    /**
     * Unsubscribes a school from modules.
     *
     * <p>Sets {@code status = inactive} rather than deleting the row, so the
     * subscription history — when a school held a module and when it stopped —
     * survives. The access gate only accepts {@code active}, so the effect is
     * identical.
     */
    @Transactional
    public int removeModules(Long schoolId, List<Long> moduleIds) {
        load(schoolId);
        int removed = 0;

        for (Long moduleId : moduleIds) {
            var subscription = schoolModules.findBySchoolIdAndModuleId(schoolId, moduleId);
            if (subscription.isPresent()) {
                subscription.get().setStatus(SchoolModule.Status.INACTIVE);
                schoolModules.save(subscription.get());
                removed++;
            }
        }
        return removed;
    }

    @Transactional
    public SchoolModuleResponse toggleModuleStatus(Long schoolId, Long moduleId) {
        load(schoolId);

        SchoolModule subscription = schoolModules.findBySchoolIdAndModuleId(schoolId, moduleId)
                .orElseThrow(() -> new ApiExceptions.ResourceNotFound(
                        "App\\Models\\SchoolModule", moduleId));

        subscription.setStatus(subscription.getStatus() == SchoolModule.Status.ACTIVE
                ? SchoolModule.Status.INACTIVE
                : SchoolModule.Status.ACTIVE);

        return toResponse(schoolModules.save(subscription));
    }

    /**
     * Assigns the same modules to many schools.
     *
     * <p>Each school is attempted independently and failures are reported rather
     * than aborting the run — one school with a bad id should not stop a
     * platform-wide rollout.
     */
    @Transactional
    public Map<String, Object> bulkAssign(List<Long> schoolIds, List<Long> moduleIds,
                                          java.time.LocalDate expiresAt) {
        int succeeded = 0;
        List<String> failures = new ArrayList<>();

        for (Long schoolId : schoolIds) {
            try {
                assignModules(schoolId, moduleIds, expiresAt);
                succeeded++;
            } catch (RuntimeException e) {
                failures.add("School " + schoolId + ": " + e.getMessage());
            }
        }

        Map<String, Object> report = new LinkedHashMap<>();
        report.put("schools_updated", succeeded);
        report.put("schools_attempted", schoolIds.size());
        report.put("failures", failures);
        return report;
    }

    // --- helpers -------------------------------------------------------------

    private School load(Long id) {
        return schools.findById(id)
                .filter(s -> s.getDeletedAt() == null)
                .orElseThrow(() -> new ApiExceptions.ResourceNotFound("App\\Models\\School", id));
    }

    private static void apply(School school, SchoolInput input) {
        if (input.name() != null) {
            school.setName(input.name());
        }
        if (input.code() != null) {
            school.setCode(input.code());
        }
        if (input.email() != null) {
            school.setEmail(input.email());
        }
        if (input.phone() != null) {
            school.setPhone(input.phone());
        }
        if (input.address() != null) {
            school.setAddress(input.address());
        }
        if (input.status() != null) {
            // The column is a boolean, not an enum: the API speaks active/inactive
            // and the entity stores is_active.
            school.setActive("active".equalsIgnoreCase(input.status()));
        }
    }

    private SchoolResponse toResponse(School s) {
        return new SchoolResponse(
                s.getId(), s.getName(), s.getCode(), s.getEmail(), s.getPhone(), s.getAddress(),
                s.isActive() ? "active" : "inactive",
                schoolModules.countActiveForSchool(s.getId()),
                s.getCreatedAt(), s.getUpdatedAt());
    }

    private static SchoolModuleResponse toResponse(SchoolModule m) {
        return new SchoolModuleResponse(
                m.getId(), m.getModule().getId(), m.getModule().getSlug(), m.getModule().getName(),
                m.getStatus() == null ? null : m.getStatus().getValue(),
                m.getExpiresAt(),
                // Computed rather than read off status — nothing expires a
                // subscription automatically (A18), so the stored status alone
                // would show a lapsed one as live.
                m.getExpiresAt() != null && m.getExpiresAt().isBefore(java.time.LocalDate.now()),
                m.getCreatedAt());
    }
}
