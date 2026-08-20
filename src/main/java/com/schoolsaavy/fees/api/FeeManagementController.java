package com.schoolsaavy.fees.api;

import com.schoolsaavy.common.web.ApiResponse;
import com.schoolsaavy.common.web.LaravelPage;
import com.schoolsaavy.common.web.RequestPagination;
import com.schoolsaavy.fees.service.ConsolidatedDuesService;
import com.schoolsaavy.fees.service.FeeManagementService;
import com.schoolsaavy.fees.service.FeeManagementService.ComponentInput;
import com.schoolsaavy.fees.service.FeeManagementService.PlanComponentInput;
import com.schoolsaavy.fees.service.FeeManagementService.PlanInput;
import com.schoolsaavy.fees.service.FeeManagementService.StructureInput;
import com.schoolsaavy.fees.service.PaymentService;
import com.schoolsaavy.fees.service.PaymentService.PaymentInput;
import com.schoolsaavy.platform.access.RequireModule;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * {@code /api/fee-management/*} — fee structures, student plans and payments.
 *
 * <p>All 17 endpoints of {@code FeeManagementController}, under the same paths.
 * The class-level {@link RequireModule} replaces the {@code checkModuleAccess}
 * preamble the source repeats in every handler.
 *
 * <p>Pagination note: the source calls {@code getAllFeeStructures($filters)} —
 * which returns a paginator — and then wraps it in
 * {@code FeeStructureResource::collection(...)}, so {@code per_page} is read from
 * the query string and honoured while the 13-key paginator envelope is preserved.
 * {@link LaravelPage} reproduces that envelope.
 */
@RestController
@RequestMapping("/api/fee-management")
@RequireModule("fee-management")
@Tag(name = "Fee management")
public class FeeManagementController {

    private final FeeManagementService feeService;
    private final PaymentService paymentService;
    private final ConsolidatedDuesService consolidatedDuesService;

    public FeeManagementController(FeeManagementService feeService,
                                   PaymentService paymentService,
                                   ConsolidatedDuesService consolidatedDuesService) {
        this.feeService = feeService;
        this.paymentService = paymentService;
        this.consolidatedDuesService = consolidatedDuesService;
    }

    // --- request bodies ------------------------------------------------------

    /**
     * {@code FeeStructureRequest}.
     *
     * <p>{@code components} is validated but its contents are checked in the
     * service, where the master-component lookup happens — splitting the rules
     * across both would mean two places to keep in step.
     */
    public record StructureBody(
            @NotNull(message = "The class id field is required.") Long class_id,
            @NotNull(message = "The academic year id field is required.") Long academic_year_id,
            @NotNull(message = "The name field is required.")
            @Size(max = 255, message = "The name field must not be greater than 255 characters.") String name,
            String description,
            @Valid List<ComponentBody> components
    ) {
        StructureInput toInput() {
            return new StructureInput(class_id, academic_year_id, name, description,
                    components == null ? null : components.stream().map(ComponentBody::toInput).toList());
        }
    }

    public record ComponentBody(
            Long master_component_id,
            String name,
            String custom_name,
            @NotNull(message = "The amount field is required.")
            @DecimalMin(value = "0", message = "The amount field must be at least 0.") BigDecimal amount,
            @NotNull(message = "The frequency field is required.") String frequency,
            Boolean is_required
    ) {
        ComponentInput toInput() {
            return new ComponentInput(master_component_id, name, custom_name, amount, frequency, is_required);
        }
    }

    /** {@code StudentFeePlanRequest}. */
    public record PlanBody(
            @NotNull(message = "The student id field is required.") Long student_id,
            @NotNull(message = "The fee structure id field is required.") Long fee_structure_id,
            LocalDate start_date,
            LocalDate end_date,
            @Valid List<PlanComponentBody> components
    ) {
        PlanInput toInput() {
            return new PlanInput(student_id, fee_structure_id, start_date, end_date,
                    components == null ? null : components.stream().map(PlanComponentBody::toInput).toList());
        }
    }

    public record PlanComponentBody(
            @NotNull(message = "The component id field is required.") Long component_id,
            Boolean is_active,
            BigDecimal custom_amount
    ) {
        PlanComponentInput toInput() {
            return new PlanComponentInput(component_id, is_active, custom_amount);
        }
    }

    /** {@code PaymentRequest}. */
    public record PaymentBody(
            @NotNull(message = "The student id field is required.") Long student_id,
            @NotNull(message = "The amount field is required.")
            @DecimalMin(value = "0.01", message = "The amount field must be at least 0.01.") BigDecimal amount,
            @NotNull(message = "The method field is required.") String method,
            LocalDateTime date,
            String status,
            @Size(max = 255, message = "The transaction id field must not be greater than 255 characters.")
            String transaction_id,
            String notes
    ) {
        PaymentInput toInput() {
            return new PaymentInput(student_id, amount, method, date, status, transaction_id, notes);
        }
    }

    // --- master components ---------------------------------------------------

    @GetMapping("/master-components")
    @Operation(summary = "List the global fee-component catalogue, grouped by category")
    public ResponseEntity<ApiResponse<Map<String, List<FeeManagementService.MasterComponentResponse>>>>
    masterComponents(@RequestParam(required = false) String category,
                     @RequestParam(name = "is_required", required = false) Boolean isRequired) {

        return ResponseEntity.ok(ApiResponse.success(
                feeService.masterComponents(category, isRequired),
                "Master fee components retrieved successfully"));
    }

    @GetMapping("/master-components/{id}")
    @Operation(summary = "Get one master fee component")
    public ResponseEntity<ApiResponse<FeeManagementService.MasterComponentResponse>>
    masterComponent(@PathVariable Long id) {
        return ResponseEntity.ok(ApiResponse.success(
                feeService.masterComponent(id), "Master fee component retrieved successfully"));
    }

    // --- fee structures ------------------------------------------------------

    @GetMapping("/structures")
    @Operation(summary = "List fee structures")
    public ResponseEntity<ApiResponse<LaravelPage<FeeManagementService.StructureResponse>>>
    listStructures(@RequestParam(name = "class_id", required = false) Long classId,
                   @RequestParam(name = "academic_year_id", required = false) Long academicYearId,
                   @RequestParam(name = "page", defaultValue = "1") int page,
                   @RequestParam(name = "per_page", defaultValue = "15") int perPage,
                   HttpServletRequest request) {

        var result = feeService.listStructures(classId, academicYearId, page - 1, perPage);
        return ResponseEntity.ok(ApiResponse.success(
                LaravelPage.from(result, RequestPagination.requestUrl(request),
                        RequestPagination.queryParams(request)),
                "Fee structures retrieved successfully"));
    }

    @PostMapping("/structures")
    @Operation(summary = "Create a fee structure")
    public ResponseEntity<ApiResponse<FeeManagementService.StructureResponse>>
    createStructure(@Valid @RequestBody StructureBody body) {
        // 201, matching the source's explicit status argument.
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(
                feeService.createStructure(body.toInput()), "Fee structure created successfully"));
    }

    @GetMapping("/structures/{id}")
    @Operation(summary = "Get a fee structure")
    public ResponseEntity<ApiResponse<FeeManagementService.StructureResponse>>
    getStructure(@PathVariable Long id) {
        return ResponseEntity.ok(ApiResponse.success(
                feeService.getStructure(id), "Fee structure retrieved successfully"));
    }

    @PutMapping("/structures/{id}")
    @Operation(summary = "Update a fee structure")
    public ResponseEntity<ApiResponse<FeeManagementService.StructureResponse>>
    updateStructure(@PathVariable Long id, @Valid @RequestBody StructureBody body) {
        return ResponseEntity.ok(ApiResponse.success(
                feeService.updateStructure(id, body.toInput()), "Fee structure updated successfully"));
    }

    @DeleteMapping("/structures/{id}")
    @Operation(summary = "Delete a fee structure")
    public ResponseEntity<ApiResponse<Object>> deleteStructure(@PathVariable Long id) {
        feeService.deleteStructure(id);
        // successResponse(null, ...) — `data` is present and null, not omitted.
        return ResponseEntity.ok(ApiResponse.success(null, "Fee structure deleted successfully"));
    }

    // --- student fee plans ---------------------------------------------------

    @GetMapping("/student-plans")
    @Operation(summary = "List student fee plans")
    public ResponseEntity<ApiResponse<LaravelPage<FeeManagementService.PlanResponse>>>
    listPlans(@RequestParam(name = "student_id", required = false) Long studentId,
              @RequestParam(name = "page", defaultValue = "1") int page,
              @RequestParam(name = "per_page", defaultValue = "15") int perPage,
              HttpServletRequest request) {

        var result = feeService.listPlans(studentId, page - 1, perPage);
        return ResponseEntity.ok(ApiResponse.success(
                LaravelPage.from(result, RequestPagination.requestUrl(request),
                        RequestPagination.queryParams(request)),
                "Student fee plans retrieved successfully"));
    }

    @PostMapping("/student-plans")
    @Operation(summary = "Enrol a student on a fee structure and generate their installments")
    public ResponseEntity<ApiResponse<FeeManagementService.PlanResponse>>
    createPlan(@Valid @RequestBody PlanBody body) {
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(
                feeService.createPlan(body.toInput()), "Student fee plan created successfully"));
    }

    @GetMapping("/student-plans/{id}")
    @Operation(summary = "Get a student fee plan")
    public ResponseEntity<ApiResponse<FeeManagementService.PlanResponse>> getPlan(@PathVariable Long id) {
        return ResponseEntity.ok(ApiResponse.success(
                feeService.getPlan(id), "Student fee plan retrieved successfully"));
    }

    @PutMapping("/student-plans/{id}")
    @Operation(summary = "Update a student fee plan")
    public ResponseEntity<ApiResponse<FeeManagementService.PlanResponse>>
    updatePlan(@PathVariable Long id, @Valid @RequestBody PlanBody body) {
        return ResponseEntity.ok(ApiResponse.success(
                feeService.updatePlan(id, body.toInput()), "Student fee plan updated successfully"));
    }

    @DeleteMapping("/student-plans/{id}")
    @Operation(summary = "Delete a student fee plan")
    public ResponseEntity<ApiResponse<Object>> deletePlan(@PathVariable Long id) {
        feeService.deletePlan(id);
        return ResponseEntity.ok(ApiResponse.success(null, "Student fee plan deleted successfully"));
    }

    /** Not in the source's route list, but the plan's schedule is otherwise unreachable. */
    @GetMapping("/student-plans/{id}/installments")
    @Operation(summary = "List a plan's installment schedule")
    public ResponseEntity<ApiResponse<List<FeeManagementService.InstallmentResponse>>>
    planInstallments(@PathVariable Long id) {
        return ResponseEntity.ok(ApiResponse.success(
                feeService.installmentsForPlan(id), "Installments retrieved successfully"));
    }

    // --- payments ------------------------------------------------------------

    @PostMapping("/payments")
    @Operation(summary = "Record a payment and credit it against outstanding installments")
    public ResponseEntity<ApiResponse<PaymentService.PaymentResponse>>
    processPayment(@Valid @RequestBody PaymentBody body) {
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(
                paymentService.record(body.toInput()), "Payment processed successfully"));
    }

    /**
     * Outstanding installments — consolidated per student by default.
     *
     * <p>The response shape depends on the arguments, which is unusual but is the
     * published contract: a {@code student_id}, or {@code consolidated=false},
     * yields the flat installment list; anything else yields one entry per student.
     */
    @GetMapping("/payments/due-installments")
    @Operation(summary = "List outstanding installments, consolidated per student by default")
    public ResponseEntity<ApiResponse<?>> dueInstallments(
            @RequestParam(name = "class_id", required = false) Long classId,
            @RequestParam(name = "academic_year_id", required = false) Long academicYearId,
            @RequestParam(name = "student_id", required = false) Long studentId,
            @RequestParam(name = "consolidated", defaultValue = "true") String consolidated) {

        if (studentId != null || "false".equalsIgnoreCase(consolidated)) {
            return ResponseEntity.ok(ApiResponse.success(
                    studentId != null
                            ? feeService.dueInstallments(studentId)
                            : feeService.dueInstallmentsForSchool(classId, academicYearId),
                    "Due installments retrieved successfully"));
        }

        return ResponseEntity.ok(ApiResponse.success(
                consolidatedDuesService.consolidate(classId, academicYearId),
                "Consolidated student dues retrieved successfully"));
    }

    @GetMapping("/payments/student-fee-details")
    @Operation(summary = "Fee position for every student, or for one class")
    public ResponseEntity<ApiResponse<List<ConsolidatedDuesService.ConsolidatedDue>>>
    studentFeeDetails(@RequestParam(name = "class_id", required = false) Long classId,
                      @RequestParam(name = "student_id", required = false) Long studentId,
                      @RequestParam(name = "academic_year_id", required = false) Long academicYearId) {

        var dues = consolidatedDuesService.consolidate(classId, academicYearId);
        if (studentId != null) {
            dues = dues.stream().filter(d -> studentId.equals(d.student().id())).toList();
        }
        return ResponseEntity.ok(ApiResponse.success(dues, "Student fee details retrieved successfully"));
    }

    @GetMapping("/payments/{studentId}/student-fee-details")
    @Operation(summary = "Detailed fee position for one student")
    public ResponseEntity<ApiResponse<Map<String, Object>>>
    detailedStudentFeeDetails(@PathVariable Long studentId,
                              @RequestParam(name = "academic_year_id", required = false) Long academicYearId) {

        return ResponseEntity.ok(ApiResponse.success(
                feeService.studentSummary(studentId),
                "Detailed student fee information retrieved successfully"));
    }

    // --- student-scoped ------------------------------------------------------

    @GetMapping("/students/{studentId}/payments")
    @Operation(summary = "A student's payment history")
    public ResponseEntity<ApiResponse<LaravelPage<PaymentService.PaymentResponse>>>
    studentPayments(@PathVariable Long studentId,
                    @RequestParam(name = "page", defaultValue = "1") int page,
                    @RequestParam(name = "per_page", defaultValue = "15") int perPage,
                    HttpServletRequest request) {

        var result = paymentService.forStudent(studentId, page - 1, perPage);
        return ResponseEntity.ok(ApiResponse.success(
                LaravelPage.from(result, RequestPagination.requestUrl(request),
                        RequestPagination.queryParams(request)),
                "Student payment history retrieved successfully"));
    }

    @GetMapping("/students/{studentId}/summary")
    @Operation(summary = "A student's billed / paid / outstanding totals")
    public ResponseEntity<ApiResponse<Map<String, Object>>>
    studentSummary(@PathVariable Long studentId,
                   @RequestParam(name = "academic_year_id", required = false) Long academicYearId) {

        return ResponseEntity.ok(ApiResponse.success(
                feeService.studentSummary(studentId), "Student fee summary retrieved successfully"));
    }
}
