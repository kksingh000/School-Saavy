package com.schoolsaavy.fees.service;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.schoolsaavy.academics.domain.AcademicYear;
import com.schoolsaavy.academics.repository.AcademicYearRepository;
import com.schoolsaavy.academics.repository.ClassRoomRepository;
import com.schoolsaavy.common.exception.ApiExceptions;
import com.schoolsaavy.common.tenancy.TenantContext;
import com.schoolsaavy.fees.domain.FeeFrequency;
import com.schoolsaavy.fees.domain.FeeInstallment;
import com.schoolsaavy.fees.domain.FeeStructure;
import com.schoolsaavy.fees.domain.FeeStructureComponent;
import com.schoolsaavy.fees.domain.MasterFeeComponent;
import com.schoolsaavy.fees.domain.StudentFeePlan;
import com.schoolsaavy.fees.domain.StudentFeePlanComponent;
import com.schoolsaavy.fees.repository.FeeInstallmentRepository;
import com.schoolsaavy.fees.repository.FeeStructureComponentRepository;
import com.schoolsaavy.fees.repository.FeeStructureRepository;
import com.schoolsaavy.fees.repository.MasterFeeComponentRepository;
import com.schoolsaavy.fees.repository.PaymentAllocationRepository;
import com.schoolsaavy.fees.repository.StudentFeePlanComponentRepository;
import com.schoolsaavy.fees.repository.StudentFeePlanRepository;
import com.schoolsaavy.identity.domain.School;
import com.schoolsaavy.identity.domain.Student;
import com.schoolsaavy.identity.repository.SchoolRepository;
import com.schoolsaavy.identity.repository.StudentRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Fee structures, student plans and installment generation — counterpart of
 * {@code App\Services\FeeManagementService}.
 *
 * <p>Installment generation runs <strong>synchronously inside the plan's
 * transaction</strong>. The source dispatches
 * {@code GenerateStudentFeeInstallments} to a queue with a five-second delay
 * "to ensure the transaction is committed", which leaves a window where a plan
 * exists with nothing owed against it — and loses the schedule entirely if the
 * job fails. The work is a dozen row inserts; there is nothing to gain by
 * deferring it.
 */
@Service
public class FeeManagementService {

    private final FeeStructureRepository structureRepository;
    private final FeeStructureComponentRepository componentRepository;
    private final StudentFeePlanRepository planRepository;
    private final StudentFeePlanComponentRepository planComponentRepository;
    private final FeeInstallmentRepository installmentRepository;
    private final MasterFeeComponentRepository masterComponentRepository;
    private final PaymentAllocationRepository allocationRepository;
    private final StudentRepository studentRepository;
    private final SchoolRepository schoolRepository;
    private final ClassRoomRepository classRepository;
    private final AcademicYearRepository academicYearRepository;

    public FeeManagementService(FeeStructureRepository structureRepository,
                                FeeStructureComponentRepository componentRepository,
                                StudentFeePlanRepository planRepository,
                                StudentFeePlanComponentRepository planComponentRepository,
                                FeeInstallmentRepository installmentRepository,
                                MasterFeeComponentRepository masterComponentRepository,
                                PaymentAllocationRepository allocationRepository,
                                StudentRepository studentRepository,
                                SchoolRepository schoolRepository,
                                ClassRoomRepository classRepository,
                                AcademicYearRepository academicYearRepository) {
        this.structureRepository = structureRepository;
        this.componentRepository = componentRepository;
        this.planRepository = planRepository;
        this.planComponentRepository = planComponentRepository;
        this.installmentRepository = installmentRepository;
        this.masterComponentRepository = masterComponentRepository;
        this.allocationRepository = allocationRepository;
        this.studentRepository = studentRepository;
        this.schoolRepository = schoolRepository;
        this.classRepository = classRepository;
        this.academicYearRepository = academicYearRepository;
    }

    // --- response shapes -----------------------------------------------------

    @JsonPropertyOrder({"id", "school_id", "class_id", "class_name", "academic_year_id",
            "academic_year", "name", "description", "components", "total_annual_amount",
            "created_at", "updated_at"})
    public record StructureResponse(
            @JsonProperty("id") Long id,
            @JsonProperty("school_id") Long schoolId,
            @JsonProperty("class_id") Long classId,
            @JsonProperty("class_name") String className,
            @JsonProperty("academic_year_id") Long academicYearId,
            @JsonProperty("academic_year") String academicYear,
            @JsonProperty("name") String name,
            @JsonProperty("description") String description,
            @JsonProperty("components") List<ComponentResponse> components,
            @JsonProperty("total_annual_amount") BigDecimal totalAnnualAmount,
            @JsonProperty("created_at") Instant createdAt,
            @JsonProperty("updated_at") Instant updatedAt
    ) {}

    @JsonPropertyOrder({"id", "master_component_id", "name", "amount", "frequency",
            "is_required", "installment_count"})
    public record ComponentResponse(
            @JsonProperty("id") Long id,
            @JsonProperty("master_component_id") Long masterComponentId,
            @JsonProperty("name") String name,
            @JsonProperty("amount") BigDecimal amount,
            @JsonProperty("frequency") String frequency,
            @JsonProperty("is_required") boolean required,
            @JsonProperty("installment_count") int installmentCount
    ) {}

    @JsonPropertyOrder({"id", "school_id", "student_id", "student_name", "fee_structure_id",
            "fee_structure_name", "start_date", "end_date", "is_active",
            "total_billed", "total_paid", "total_outstanding", "created_at", "updated_at"})
    public record PlanResponse(
            @JsonProperty("id") Long id,
            @JsonProperty("school_id") Long schoolId,
            @JsonProperty("student_id") Long studentId,
            @JsonProperty("student_name") String studentName,
            @JsonProperty("fee_structure_id") Long feeStructureId,
            @JsonProperty("fee_structure_name") String feeStructureName,
            @JsonProperty("start_date") LocalDate startDate,
            @JsonProperty("end_date") LocalDate endDate,
            @JsonProperty("is_active") boolean active,
            @JsonProperty("total_billed") BigDecimal totalBilled,
            @JsonProperty("total_paid") BigDecimal totalPaid,
            @JsonProperty("total_outstanding") BigDecimal totalOutstanding,
            @JsonProperty("created_at") Instant createdAt,
            @JsonProperty("updated_at") Instant updatedAt
    ) {}

    @JsonPropertyOrder({"id", "student_fee_plan_id", "component_id", "component_name",
            "installment_no", "due_date", "amount", "paid_amount", "outstanding", "status"})
    public record InstallmentResponse(
            @JsonProperty("id") Long id,
            @JsonProperty("student_fee_plan_id") Long planId,
            @JsonProperty("component_id") Long componentId,
            @JsonProperty("component_name") String componentName,
            @JsonProperty("installment_no") int installmentNo,
            @JsonProperty("due_date") LocalDate dueDate,
            @JsonProperty("amount") BigDecimal amount,
            @JsonProperty("paid_amount") BigDecimal paidAmount,
            @JsonProperty("outstanding") BigDecimal outstanding,
            @JsonProperty("status") String status
    ) {}

    public record ComponentInput(Long masterComponentId, String name, String customName,
                                 BigDecimal amount, String frequency, Boolean required) {}

    public record StructureInput(Long classId, Long academicYearId, String name,
                                 String description, List<ComponentInput> components) {}

    public record PlanComponentInput(Long componentId, Boolean active, BigDecimal customAmount) {}

    public record PlanInput(Long studentId, Long feeStructureId, LocalDate startDate,
                            LocalDate endDate, List<PlanComponentInput> components) {}

    // --- master components ---------------------------------------------------

    /** The global catalogue, grouped by category as the source returns it. */
    @Transactional(readOnly = true)
    public Map<String, List<MasterComponentResponse>> masterComponents(String category, Boolean required) {
        List<MasterFeeComponent> components;
        if (category != null && !category.isBlank()) {
            components = masterComponentRepository.findByActiveTrueAndCategoryOrderByNameAsc(category);
        } else if (required != null) {
            components = masterComponentRepository.findByActiveTrueAndRequiredOrderByNameAsc(required);
        } else {
            components = masterComponentRepository.findByActiveTrueOrderByCategoryAscNameAsc();
        }

        Map<String, List<MasterComponentResponse>> grouped = new LinkedHashMap<>();
        for (MasterFeeComponent c : components) {
            grouped.computeIfAbsent(c.getCategory(), k -> new ArrayList<>()).add(toResponse(c));
        }
        return grouped;
    }

    @Transactional(readOnly = true)
    public MasterComponentResponse masterComponent(Long id) {
        return masterComponentRepository.findById(id)
                .filter(MasterFeeComponent::isActive)
                .map(FeeManagementService::toResponse)
                .orElseThrow(() -> new ApiExceptions.ResourceNotFound(
                        "App\\Models\\MasterFeeComponent", id));
    }

    @JsonPropertyOrder({"id", "name", "description", "category", "is_required",
            "default_frequency", "is_active"})
    public record MasterComponentResponse(
            @JsonProperty("id") Long id,
            @JsonProperty("name") String name,
            @JsonProperty("description") String description,
            @JsonProperty("category") String category,
            @JsonProperty("is_required") boolean required,
            @JsonProperty("default_frequency") String defaultFrequency,
            @JsonProperty("is_active") boolean active
    ) {}

    // --- fee structures ------------------------------------------------------

    @Transactional(readOnly = true)
    public Page<StructureResponse> listStructures(Long classId, Long academicYearId,
                                                  int page, int perPage) {
        Long schoolId = TenantContext.requireSchoolId();
        var pageable = PageRequest.of(page, perPage);

        Page<FeeStructure> structures;
        if (classId != null) {
            structures = structureRepository.findBySchoolIdAndClassRoomId(schoolId, classId, pageable);
        } else if (academicYearId != null) {
            structures = structureRepository.findBySchoolIdAndAcademicYearId(schoolId, academicYearId, pageable);
        } else {
            structures = structureRepository.findBySchoolId(schoolId, pageable);
        }
        return structures.map(this::toResponseWithComponents);
    }

    @Transactional(readOnly = true)
    public StructureResponse getStructure(Long id) {
        return toResponseWithComponents(loadStructure(id));
    }

    @Transactional
    public StructureResponse createStructure(StructureInput input) {
        Long schoolId = TenantContext.requireSchoolId();
        School school = schoolRepository.findById(schoolId)
                .orElseThrow(() -> new ApiExceptions.ResourceNotFound("School not found"));

        requireDistinctMasterComponents(input.components());

        FeeStructure structure = new FeeStructure();
        structure.setSchool(school);
        structure.setClassRoom(classRepository.findByIdAndSchoolId(input.classId(), schoolId)
                .orElseThrow(() -> ApiExceptions.Validation.of("class_id", "The selected class id is invalid.")));
        structure.setAcademicYear(requireAcademicYear(input.academicYearId(), schoolId));
        structure.setName(input.name());
        structure.setDescription(input.description());

        FeeStructure saved = structureRepository.save(structure);
        replaceComponents(saved, input.components());

        return toResponseWithComponents(saved);
    }

    @Transactional
    public StructureResponse updateStructure(Long id, StructureInput input) {
        FeeStructure structure = loadStructure(id);
        Long schoolId = structure.getSchool().getId();

        if (input.name() != null) {
            structure.setName(input.name());
        }
        if (input.description() != null) {
            structure.setDescription(input.description());
        }
        if (input.classId() != null) {
            structure.setClassRoom(classRepository.findByIdAndSchoolId(input.classId(), schoolId)
                    .orElseThrow(() -> ApiExceptions.Validation.of("class_id", "The selected class id is invalid.")));
        }
        if (input.academicYearId() != null) {
            structure.setAcademicYear(requireAcademicYear(input.academicYearId(), schoolId));
        }

        if (input.components() != null) {
            requireDistinctMasterComponents(input.components());
            replaceComponents(structure, input.components());
        }

        return toResponseWithComponents(structureRepository.save(structure));
    }

    @Transactional
    public void deleteStructure(Long id) {
        FeeStructure structure = loadStructure(id);

        if (structureRepository.hasStudentPlans(id)) {
            throw new ApiExceptions.BusinessRule(
                    "Cannot delete fee structure as it is assigned to students");
        }

        componentRepository.deleteByFeeStructureId(id);
        structureRepository.delete(structure);
    }

    // --- student fee plans ---------------------------------------------------

    @Transactional(readOnly = true)
    public Page<PlanResponse> listPlans(Long studentId, int page, int perPage) {
        Long schoolId = TenantContext.requireSchoolId();
        var pageable = PageRequest.of(page, perPage);

        Page<StudentFeePlan> plans = studentId != null
                ? planRepository.findBySchoolIdAndStudentId(schoolId, studentId, pageable)
                : planRepository.findBySchoolId(schoolId, pageable);

        return plans.map(this::toResponseWithTotals);
    }

    @Transactional(readOnly = true)
    public PlanResponse getPlan(Long id) {
        return toResponseWithTotals(loadPlan(id));
    }

    /**
     * Enrols a student on a fee structure and generates their installments.
     *
     * <p>Required components are attached automatically; optional ones only when
     * listed. When no component list is supplied at all, every component is
     * attached but optional ones start <em>inactive</em> — matching the source.
     */
    @Transactional
    public PlanResponse createPlan(PlanInput input) {
        Long schoolId = TenantContext.requireSchoolId();
        School school = schoolRepository.findById(schoolId)
                .orElseThrow(() -> new ApiExceptions.ResourceNotFound("School not found"));

        Student student = requireStudent(input.studentId(), schoolId);
        FeeStructure structure = loadStructure(input.feeStructureId());

        if (planRepository.existsBySchoolIdAndStudentIdAndFeeStructureId(
                schoolId, student.getId(), structure.getId())) {
            throw new ApiExceptions.BusinessRule(
                    "A fee plan already exists for this student with the same fee structure");
        }

        StudentFeePlan plan = new StudentFeePlan();
        plan.setSchool(school);
        plan.setStudent(student);
        plan.setFeeStructure(structure);
        plan.setStartDate(input.startDate() != null ? input.startDate() : LocalDate.now());
        plan.setEndDate(input.endDate());
        plan.setActive(true);

        StudentFeePlan saved = planRepository.save(plan);
        attachComponents(saved, structure, input.components());
        regenerateInstallments(saved);

        return toResponseWithTotals(saved);
    }

    @Transactional
    public PlanResponse updatePlan(Long id, PlanInput input) {
        StudentFeePlan plan = loadPlan(id);

        if (input.startDate() != null) {
            plan.setStartDate(input.startDate());
        }
        if (input.endDate() != null) {
            plan.setEndDate(input.endDate());
        }

        if (input.components() != null) {
            planComponentRepository.deleteByStudentFeePlanId(id);
            attachComponents(plan, plan.getFeeStructure(), input.components());
            regenerateInstallments(plan);
        }

        return toResponseWithTotals(planRepository.save(plan));
    }

    /**
     * Deletes a plan, refusing once money has been credited against it.
     *
     * <p>Removing installments that carry allocations would orphan the payment
     * audit trail.
     */
    @Transactional
    public void deletePlan(Long id) {
        StudentFeePlan plan = loadPlan(id);

        if (allocationRepository.existsForPlan(id)) {
            throw new ApiExceptions.BusinessRule(
                    "Cannot delete fee plan as it has payments associated with it");
        }

        installmentRepository.deleteByStudentFeePlanId(id);
        planComponentRepository.deleteByStudentFeePlanId(id);
        planRepository.delete(plan);
    }

    @Transactional(readOnly = true)
    public List<InstallmentResponse> installmentsForPlan(Long planId) {
        loadPlan(planId);
        return installmentRepository.findByStudentFeePlanIdOrderByDueDateAsc(planId)
                .stream().map(FeeManagementService::toResponse).toList();
    }

    /** A student's outstanding installments, oldest first. */
    @Transactional(readOnly = true)
    public List<InstallmentResponse> dueInstallments(Long studentId) {
        Long schoolId = TenantContext.requireSchoolId();
        return installmentRepository.findOutstandingForStudent(schoolId, studentId)
                .stream().map(FeeManagementService::toResponse).toList();
    }

    /**
     * Every outstanding installment in the school, flat rather than consolidated.
     *
     * <p>Reached by {@code consolidated=false}. Unlike the per-student view this
     * can be large, so callers that only need totals should use the consolidated
     * shape instead.
     */
    @Transactional(readOnly = true)
    public List<InstallmentResponse> dueInstallmentsForSchool(Long classId, Long academicYearId) {
        Long schoolId = TenantContext.requireSchoolId();
        return installmentRepository.findOutstandingForSchool(schoolId, classId, academicYearId)
                .stream().map(FeeManagementService::toResponse).toList();
    }

    /** Billed / paid / outstanding for one student. */
    @Transactional(readOnly = true)
    public Map<String, Object> studentSummary(Long studentId) {
        Long schoolId = TenantContext.requireSchoolId();
        Student student = requireStudent(studentId, schoolId);

        var totals = installmentRepository.totalsForStudent(schoolId, studentId);
        BigDecimal billed = totals.getTotalBilled();
        BigDecimal paid = totals.getTotalPaid();

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("student_id", student.getId());
        payload.put("student_name", student.getFullName());
        payload.put("total_billed", billed);
        payload.put("total_paid", paid);
        payload.put("total_outstanding", billed.subtract(paid));
        payload.put("outstanding_installments", dueInstallments(studentId));
        return payload;
    }

    // --- installment generation ---------------------------------------------

    /**
     * Rebuilds a plan's installment schedule from its active components.
     *
     * <p>Deletes and recreates, matching the source. Safe only because
     * {@link #deletePlan} and this path both refuse once allocations exist — a
     * regeneration that dropped credited installments would orphan payments.
     */
    @Transactional
    public void regenerateInstallments(StudentFeePlan plan) {
        if (allocationRepository.existsForPlan(plan.getId())) {
            throw new ApiExceptions.BusinessRule(
                    "Cannot regenerate installments for a plan that already has payments allocated.");
        }

        installmentRepository.deleteByStudentFeePlanId(plan.getId());
        installmentRepository.flush();

        for (StudentFeePlanComponent planComponent :
                planComponentRepository.findByStudentFeePlanIdAndActiveTrue(plan.getId())) {

            FeeStructureComponent component = planComponent.getComponent();
            FeeFrequency frequency = component.getFrequency();

            for (InstallmentSchedule.Installment scheduled : InstallmentSchedule.generate(
                    planComponent.effectiveAmount(), frequency, plan.getStartDate())) {

                FeeInstallment installment = new FeeInstallment();
                installment.setSchool(plan.getSchool());
                installment.setStudentFeePlan(plan);
                installment.setComponent(component);
                installment.setInstallmentNo(scheduled.number());
                installment.setDueDate(scheduled.dueDate());
                installment.setAmount(scheduled.amount());
                installment.setPaidAmount(BigDecimal.ZERO);
                installmentRepository.save(installment);
            }
        }
    }

    // --- helpers -------------------------------------------------------------

    private void attachComponents(StudentFeePlan plan, FeeStructure structure,
                                  List<PlanComponentInput> selected) {
        List<FeeStructureComponent> all = componentRepository.findByFeeStructureId(structure.getId());

        for (FeeStructureComponent component : all) {
            boolean required = component.isRequired();

            PlanComponentInput match = selected == null ? null : selected.stream()
                    .filter(s -> component.getId().equals(s.componentId()))
                    .findFirst().orElse(null);

            // Required components are always attached and always active. Optional
            // ones are attached either way, but only active when selected — which
            // is how the source represents "not taking transport".
            boolean active = required || (match != null && !Boolean.FALSE.equals(match.active()));

            if (!required && selected != null && match == null) {
                active = false;
            }

            StudentFeePlanComponent planComponent = new StudentFeePlanComponent();
            planComponent.setStudentFeePlan(plan);
            planComponent.setComponent(component);
            planComponent.setActive(active);
            planComponent.setCustomAmount(match == null ? null : match.customAmount());
            planComponentRepository.save(planComponent);
        }
        planComponentRepository.flush();
    }

    private void replaceComponents(FeeStructure structure, List<ComponentInput> components) {
        componentRepository.deleteByFeeStructureId(structure.getId());
        componentRepository.flush();

        if (components == null) {
            return;
        }

        for (ComponentInput input : components) {
            FeeStructureComponent component = new FeeStructureComponent();
            component.setFeeStructure(structure);
            component.setAmount(input.amount());
            component.setFrequency(FeeFrequency.fromValue(input.frequency()));

            if (input.masterComponentId() != null) {
                MasterFeeComponent master = masterComponentRepository.findById(input.masterComponentId())
                        .orElseThrow(() -> ApiExceptions.Validation.of(
                                "master_component_id", "The selected master component id is invalid."));
                component.setMasterComponent(master);
                component.setCustomName(input.customName());
                // Falls back to the master component's default when not stated.
                component.setRequired(input.required() != null ? input.required() : master.isRequired());
            } else {
                component.setComponentName(input.name());
                component.setRequired(input.required() == null || input.required());
            }

            componentRepository.save(component);
        }
        componentRepository.flush();
    }

    /** The structure's unique key is {@code (fee_structure_id, master_component_id)}. */
    private static void requireDistinctMasterComponents(List<ComponentInput> components) {
        if (components == null) {
            return;
        }
        List<Long> masterIds = components.stream()
                .map(ComponentInput::masterComponentId)
                .filter(java.util.Objects::nonNull)
                .toList();

        if (masterIds.size() != masterIds.stream().distinct().count()) {
            throw new ApiExceptions.BusinessRule(
                    "Duplicate master components are not allowed in the same fee structure");
        }
    }

    private FeeStructure loadStructure(Long id) {
        Long schoolId = TenantContext.requireSchoolId();
        return structureRepository.findByIdAndSchoolId(id, schoolId)
                .orElseThrow(() -> new ApiExceptions.ResourceNotFound("App\\Models\\FeeStructure", id));
    }

    private StudentFeePlan loadPlan(Long id) {
        Long schoolId = TenantContext.requireSchoolId();
        return planRepository.findByIdAndSchoolId(id, schoolId)
                .orElseThrow(() -> new ApiExceptions.ResourceNotFound("App\\Models\\StudentFeePlan", id));
    }

    private AcademicYear requireAcademicYear(Long id, Long schoolId) {
        AcademicYear year = academicYearRepository.findById(id)
                .orElseThrow(() -> ApiExceptions.Validation.of(
                        "academic_year_id", "The selected academic year id is invalid."));
        if (!year.getSchool().getId().equals(schoolId)) {
            throw ApiExceptions.Validation.of("academic_year_id", "The selected academic year id is invalid.");
        }
        return year;
    }

    private Student requireStudent(Long id, Long schoolId) {
        Student s = studentRepository.findById(id)
                .orElseThrow(() -> ApiExceptions.Validation.of("student_id", "The selected student id is invalid."));
        if (!s.getSchool().getId().equals(schoolId)) {
            throw ApiExceptions.Validation.of("student_id", "The selected student id is invalid.");
        }
        return s;
    }

    private StructureResponse toResponseWithComponents(FeeStructure s) {
        List<FeeStructureComponent> components = componentRepository.findByFeeStructureId(s.getId());

        BigDecimal total = components.stream()
                .map(FeeStructureComponent::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        return new StructureResponse(
                s.getId(), s.getSchool().getId(),
                s.getClassRoom().getId(), s.getClassRoom().getDisplayName(),
                s.getAcademicYear().getId(), s.getAcademicYear().getYearLabel(),
                s.getName(), s.getDescription(),
                components.stream().map(FeeManagementService::toResponse).toList(),
                total, s.getCreatedAt(), s.getUpdatedAt());
    }

    private PlanResponse toResponseWithTotals(StudentFeePlan p) {
        var totals = installmentRepository.totalsForStudent(
                p.getSchool().getId(), p.getStudent().getId());

        BigDecimal billed = totals.getTotalBilled();
        BigDecimal paid = totals.getTotalPaid();

        return new PlanResponse(
                p.getId(), p.getSchool().getId(),
                p.getStudent().getId(), p.getStudent().getFullName(),
                p.getFeeStructure().getId(), p.getFeeStructure().getName(),
                p.getStartDate(), p.getEndDate(), p.isActive(),
                billed, paid, billed.subtract(paid),
                p.getCreatedAt(), p.getUpdatedAt());
    }

    private static ComponentResponse toResponse(FeeStructureComponent c) {
        return new ComponentResponse(
                c.getId(),
                c.getMasterComponent() == null ? null : c.getMasterComponent().getId(),
                c.label(), c.getAmount(),
                c.getFrequency() == null ? null : c.getFrequency().getValue(),
                c.isRequired(),
                c.getFrequency() == null ? 0 : c.getFrequency().installmentCount());
    }

    private static MasterComponentResponse toResponse(MasterFeeComponent c) {
        return new MasterComponentResponse(
                c.getId(), c.getName(), c.getDescription(), c.getCategory(), c.isRequired(),
                c.getDefaultFrequency() == null ? null : c.getDefaultFrequency().getValue(),
                c.isActive());
    }

    private static InstallmentResponse toResponse(FeeInstallment i) {
        return new InstallmentResponse(
                i.getId(), i.getStudentFeePlan().getId(),
                i.getComponent().getId(), i.getComponent().label(),
                i.getInstallmentNo(), i.getDueDate(), i.getAmount(), i.getPaidAmount(),
                i.outstanding(),
                i.getStatus() == null ? null : i.getStatus().getValue());
    }
}
