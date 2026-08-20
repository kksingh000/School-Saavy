package com.schoolsaavy.platform.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.schoolsaavy.common.exception.ApiExceptions;
import com.schoolsaavy.common.tenancy.TenantContext;
import com.schoolsaavy.identity.domain.School;
import com.schoolsaavy.identity.repository.SchoolRepository;
import com.schoolsaavy.platform.api.dto.ModuleDtos;
import com.schoolsaavy.platform.domain.Module;
import com.schoolsaavy.platform.domain.SchoolModule;
import com.schoolsaavy.platform.repository.ModuleRepository;
import com.schoolsaavy.platform.repository.SchoolModuleRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;

/**
 * Feature-flag and subscription management — the counterpart of
 * {@code ModuleController}, whose logic sits in the controller in the source.
 */
@Service
public class ModuleService {

    private static final String SUBSCRIPTION_MONTHLY = "monthly";
    private static final String SUBSCRIPTION_YEARLY = "yearly";

    private final ModuleRepository moduleRepository;
    private final SchoolModuleRepository schoolModuleRepository;
    private final SchoolRepository schoolRepository;
    private final ObjectMapper objectMapper;

    public ModuleService(ModuleRepository moduleRepository,
                         SchoolModuleRepository schoolModuleRepository,
                         SchoolRepository schoolRepository,
                         ObjectMapper objectMapper) {
        this.moduleRepository = moduleRepository;
        this.schoolModuleRepository = schoolModuleRepository;
        this.schoolRepository = schoolRepository;
        this.objectMapper = objectMapper;
    }

    /** Active modules, ordered by {@code sort_order}. */
    @Transactional(readOnly = true)
    public List<ModuleDtos.ModuleResponse> listActive() {
        return moduleRepository.findByActiveTrueOrderBySortOrderAscNameAsc().stream()
                .map(module -> toResponse(module, null))
                .toList();
    }

    @Transactional(readOnly = true)
    public ModuleDtos.ModuleResponse get(Long id) {
        Module module = moduleRepository.findById(id)
                .orElseThrow(() -> new ApiExceptions.ResourceNotFound("App\\Models\\Module", id));
        return toResponse(module, null);
    }

    /** The trimmed column set {@code getModulePricing()} selects. */
    @Transactional(readOnly = true)
    public List<ModuleDtos.ModulePricingResponse> pricing() {
        return moduleRepository.findByActiveTrueOrderBySortOrderAscNameAsc().stream()
                .map(m -> new ModuleDtos.ModulePricingResponse(
                        m.getId(), m.getName(), m.getSlug(), m.getDescription(),
                        ModuleDtos.toDecimalString(m.getMonthlyPrice()),
                        ModuleDtos.toDecimalString(m.getYearlyPrice()),
                        m.getFeatures()))
                .toList();
    }

    /** The caller's school's modules, each carrying its subscription pivot. */
    @Transactional(readOnly = true)
    public List<ModuleDtos.ModuleResponse> forCurrentSchool() {
        Long schoolId = TenantContext.requireSchoolId();
        return schoolModuleRepository.findBySchoolId(schoolId).stream()
                .map(sm -> toResponse(sm.getModule(), sm))
                .toList();
    }

    /**
     * Grants one module to the caller's school.
     *
     * <p>Re-activating an already-active grant is rejected, matching the source's
     * {@code "Module is already activated for this school"}. A grant in any other
     * status ({@code trial}, {@code inactive}, {@code expired}) is upgraded in
     * place, reproducing {@code syncWithoutDetaching}.
     */
    @Transactional
    public void activate(Long moduleId, ModuleDtos.ActivateModuleRequest request) {
        Long schoolId = TenantContext.requireSchoolId();
        School school = schoolRepository.findById(schoolId)
                .orElseThrow(() -> new ApiExceptions.ResourceNotFound("School not found"));

        Module module = moduleRepository.findById(moduleId)
                .orElseThrow(() -> new ApiExceptions.ResourceNotFound("App\\Models\\Module", moduleId));

        SchoolModule grant = schoolModuleRepository
                .findBySchoolIdAndModuleId(schoolId, moduleId)
                .orElseGet(SchoolModule::new);

        if (grant.getId() != null && grant.getStatus() == SchoolModule.Status.ACTIVE) {
            throw new ApiExceptions.BusinessRule("Module is already activated for this school");
        }

        grant.setSchool(school);
        grant.setModule(module);
        grant.setActivatedAt(LocalDate.now());
        grant.setExpiresAt(resolveExpiry(request.expiresAt(), request.subscriptionType()));
        grant.setStatus(SchoolModule.Status.ACTIVE);
        // The source writes json_encode($request->settings ?? []) — an empty array,
        // not null, when no settings are supplied.
        grant.setSettings(request.settings() != null
                ? request.settings()
                : objectMapper.createArrayNode());

        schoolModuleRepository.save(grant);
    }

    /**
     * Revokes a module by flipping its status to {@code inactive}.
     *
     * <p>The grant row is kept rather than deleted, so the activation history and
     * any per-school settings survive.
     */
    @Transactional
    public void deactivate(Long moduleId) {
        Long schoolId = TenantContext.requireSchoolId();

        SchoolModule grant = schoolModuleRepository.findBySchoolIdAndModuleId(schoolId, moduleId)
                .orElseThrow(() -> new ApiExceptions.ResourceNotFound(
                        "Module is not activated for this school"));

        grant.setStatus(SchoolModule.Status.INACTIVE);
        schoolModuleRepository.save(grant);
    }

    /**
     * Grants every active module at once.
     *
     * <p>The source calls {@code sync()} here rather than
     * {@code syncWithoutDetaching()}, which <strong>detaches any module not in the
     * list</strong>. Since the list is "all active modules", the practical effect
     * is that grants for modules since deactivated in the catalogue are removed.
     * Reproduced by deleting grants whose module is no longer active.
     */
    @Transactional
    public ModuleDtos.ActivateAllResponse activateAll(ModuleDtos.ActivateModuleRequest request) {
        Long schoolId = TenantContext.requireSchoolId();
        School school = schoolRepository.findById(schoolId)
                .orElseThrow(() -> new ApiExceptions.ResourceNotFound("School not found"));

        String subscriptionType = request.subscriptionType() != null
                ? request.subscriptionType()
                : SUBSCRIPTION_YEARLY;                 // PHP default: 'yearly'
        LocalDate expiresAt = resolveExpiry(request.expiresAt(), subscriptionType);

        List<Module> active = moduleRepository.findByActiveTrueOrderBySortOrderAscNameAsc();
        List<SchoolModule> existing = schoolModuleRepository.findBySchoolId(schoolId);

        // sync() semantics: drop grants whose module is not in the target set.
        List<Long> activeIds = active.stream().map(Module::getId).toList();
        existing.stream()
                .filter(sm -> !activeIds.contains(sm.getModule().getId()))
                .forEach(schoolModuleRepository::delete);

        for (Module module : active) {
            SchoolModule grant = existing.stream()
                    .filter(sm -> sm.getModule().getId().equals(module.getId()))
                    .findFirst()
                    .orElseGet(SchoolModule::new);

            grant.setSchool(school);
            grant.setModule(module);
            grant.setActivatedAt(LocalDate.now());
            grant.setExpiresAt(expiresAt);
            grant.setStatus(SchoolModule.Status.ACTIVE);
            grant.setSettings(objectMapper.createArrayNode());
            schoolModuleRepository.save(grant);
        }

        return new ModuleDtos.ActivateAllResponse(active.size(), subscriptionType, expiresAt);
    }

    /**
     * Whether the caller's school may use a feature — the equivalent of
     * {@code BaseController::checkModuleAccess($slug)}.
     *
     * <p>Status-only; expiry is not consulted (A18).
     */
    @Transactional(readOnly = true)
    public boolean hasModuleAccess(String slug) {
        Long schoolId = TenantContext.schoolId();
        return schoolId != null && schoolModuleRepository.hasActiveModule(schoolId, slug);
    }

    // -------------------------------------------------------------------------

    /**
     * {@code $request->expires_at ?? now()->addMonths($type === 'monthly' ? 1 : 12)}.
     *
     * <p>Note the fallback treats anything other than the literal {@code monthly}
     * as yearly, including a null subscription type.
     */
    private static LocalDate resolveExpiry(LocalDate explicit, String subscriptionType) {
        if (explicit != null) {
            return explicit;
        }
        int months = SUBSCRIPTION_MONTHLY.equals(subscriptionType) ? 1 : 12;
        return LocalDate.now().plusMonths(months);
    }

    private ModuleDtos.ModuleResponse toResponse(Module module, SchoolModule grant) {
        ModuleDtos.SubscriptionResponse subscription = grant == null ? null
                : new ModuleDtos.SubscriptionResponse(
                        grant.getActivatedAt(),
                        grant.getExpiresAt(),
                        grant.getStatus() != null ? grant.getStatus().getValue() : null,
                        grant.getSettings());

        return new ModuleDtos.ModuleResponse(
                module.getId(),
                module.getName(),
                module.getSlug(),
                module.getDescription(),
                ModuleDtos.toDecimalString(module.getMonthlyPrice()),
                ModuleDtos.toDecimalString(module.getYearlyPrice()),
                module.getFeatures(),
                module.isActive(),
                module.getSortOrder(),
                subscription,
                module.getCreatedAt(),
                module.getUpdatedAt());
    }
}
