package com.schoolsaavy.fees.service;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.schoolsaavy.common.exception.ApiExceptions;
import com.schoolsaavy.common.tenancy.TenantContext;
import com.schoolsaavy.fees.domain.FeeInstallment;
import com.schoolsaavy.fees.domain.Payment;
import com.schoolsaavy.fees.domain.PaymentAllocation;
import com.schoolsaavy.fees.domain.PaymentMethod;
import com.schoolsaavy.fees.domain.PaymentStatus;
import com.schoolsaavy.fees.event.FeeEvents;
import com.schoolsaavy.fees.repository.FeeInstallmentRepository;
import com.schoolsaavy.fees.repository.PaymentAllocationRepository;
import com.schoolsaavy.fees.repository.PaymentRepository;
import com.schoolsaavy.identity.domain.School;
import com.schoolsaavy.identity.domain.Student;
import com.schoolsaavy.identity.repository.SchoolRepository;
import com.schoolsaavy.identity.repository.StudentRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Recording payments and crediting them against outstanding installments.
 *
 * <h2>This is the D-006 fix</h2>
 * The source records the payment, then dispatches {@code AllocatePayment} as a
 * queued job with {@code $tries = 3}. That job writes allocation rows and updates
 * {@code paid_amount} in a loop <strong>outside any transaction</strong> — so a
 * failure partway through leaves partial allocations, and the retry re-runs the
 * whole loop from the top, <strong>double-crediting</strong> installments it had
 * already paid down.
 *
 * <p>Three changes close that:
 * <ol>
 *   <li><b>Allocation happens inside the payment's transaction.</b> A payment and
 *       its allocations commit together or not at all, so there is no window in
 *       which money is recorded but unapplied.</li>
 *   <li><b>The outstanding installments are locked</b> {@code FOR UPDATE}, so two
 *       concurrent payments for the same student cannot both read the same
 *       {@code paid_amount} and over-credit.</li>
 *   <li><b>Allocation is idempotent.</b> {@link #allocate} refuses to run twice
 *       for the same payment, so a retry at any level cannot double-credit.</li>
 * </ol>
 *
 * <p>The {@code PaymentReceived} event still fires <em>after commit</em>, matching
 * the source's deliberate ordering.
 */
@Service
public class PaymentService {

    private static final Logger log = LoggerFactory.getLogger(PaymentService.class);

    private final PaymentRepository paymentRepository;
    private final PaymentAllocationRepository allocationRepository;
    private final FeeInstallmentRepository installmentRepository;
    private final StudentRepository studentRepository;
    private final SchoolRepository schoolRepository;
    private final ApplicationEventPublisher events;

    public PaymentService(PaymentRepository paymentRepository,
                          PaymentAllocationRepository allocationRepository,
                          FeeInstallmentRepository installmentRepository,
                          StudentRepository studentRepository,
                          SchoolRepository schoolRepository,
                          ApplicationEventPublisher events) {
        this.paymentRepository = paymentRepository;
        this.allocationRepository = allocationRepository;
        this.installmentRepository = installmentRepository;
        this.studentRepository = studentRepository;
        this.schoolRepository = schoolRepository;
        this.events = events;
    }

    @JsonPropertyOrder({"id", "school_id", "student_id", "student_name", "amount", "method",
            "date", "status", "transaction_id", "notes", "allocated_amount",
            "unallocated_amount", "allocations", "created_at", "updated_at"})
    public record PaymentResponse(
            @JsonProperty("id") Long id,
            @JsonProperty("school_id") Long schoolId,
            @JsonProperty("student_id") Long studentId,
            @JsonProperty("student_name") String studentName,
            @JsonProperty("amount") BigDecimal amount,
            @JsonProperty("method") String method,
            @JsonProperty("date") LocalDateTime date,
            @JsonProperty("status") String status,
            @JsonProperty("transaction_id") String transactionId,
            @JsonProperty("notes") String notes,
            @JsonProperty("allocated_amount") BigDecimal allocatedAmount,
            @JsonProperty("unallocated_amount") BigDecimal unallocatedAmount,
            @JsonProperty("allocations") List<AllocationResponse> allocations,
            @JsonProperty("created_at") java.time.Instant createdAt,
            @JsonProperty("updated_at") java.time.Instant updatedAt
    ) {}

    @JsonPropertyOrder({"id", "installment_id", "component_name", "due_date", "amount"})
    public record AllocationResponse(
            @JsonProperty("id") Long id,
            @JsonProperty("installment_id") Long installmentId,
            @JsonProperty("component_name") String componentName,
            @JsonProperty("due_date") java.time.LocalDate dueDate,
            @JsonProperty("amount") BigDecimal amount
    ) {}

    public record PaymentInput(
            Long studentId, BigDecimal amount, String method,
            LocalDateTime date, String status, String transactionId, String notes
    ) {}

    /**
     * Records a payment and immediately credits it against what is owed.
     *
     * <p>Unlike the source this is synchronous. Queueing the allocation bought
     * nothing — the work is a handful of row updates — and cost the atomicity that
     * makes double-crediting impossible.
     */
    @Transactional
    public PaymentResponse record(PaymentInput input) {
        Long schoolId = TenantContext.requireSchoolId();

        School school = schoolRepository.findById(schoolId)
                .orElseThrow(() -> new ApiExceptions.ResourceNotFound("School not found"));
        Student student = requireStudent(input.studentId(), schoolId);

        if (input.amount() == null || input.amount().signum() <= 0) {
            throw ApiExceptions.Validation.of("amount", "The amount field must be greater than 0.");
        }

        Payment payment = new Payment();
        payment.setSchool(school);
        payment.setStudent(student);
        payment.setAmount(input.amount());
        payment.setMethod(PaymentMethod.fromValue(input.method()));
        payment.setDate(input.date() != null ? input.date() : LocalDateTime.now());
        payment.setStatus(input.status() != null
                ? PaymentStatus.fromValue(input.status())
                : PaymentStatus.SUCCESS);
        payment.setTransactionId(input.transactionId());
        payment.setNotes(input.notes());

        Payment saved = paymentRepository.save(payment);

        List<PaymentAllocation> allocations = allocate(saved);

        // Fires after the transaction commits, so a rolled-back payment never
        // notifies a parent that money was received.
        events.publishEvent(new FeeEvents.PaymentReceived(
                schoolId, student.getId(), saved.getId(), saved.getAmount(), saved.getDate()));

        return toResponse(saved, allocations);
    }

    /**
     * Credits a payment against outstanding installments, oldest first.
     *
     * <p><b>Idempotent.</b> If allocations already exist for this payment the call
     * is a no-op returning what is already there — which is precisely what stops a
     * retry double-crediting.
     *
     * <p>Only {@code Success} payments are allocated, matching the source.
     */
    @Transactional
    public List<PaymentAllocation> allocate(Payment payment) {
        if (!payment.getStatus().isAllocatable()) {
            log.debug("Payment {} has status {}; skipping allocation",
                    payment.getId(), payment.getStatus().getValue());
            return List.of();
        }

        if (allocationRepository.existsByPaymentId(payment.getId())) {
            // The guard the source lacks entirely.
            log.debug("Payment {} is already allocated; skipping", payment.getId());
            return allocationRepository.findByPaymentId(payment.getId());
        }

        // Locked FOR UPDATE, and scoped by school as well as student (A10).
        List<FeeInstallment> outstanding = installmentRepository.lockOutstandingForStudent(
                payment.getSchool().getId(), payment.getStudent().getId());

        Map<Long, FeeInstallment> byId = new HashMap<>();
        List<PaymentAllocator.Outstanding> candidates = new ArrayList<>(outstanding.size());
        for (FeeInstallment installment : outstanding) {
            byId.put(installment.getId(), installment);
            candidates.add(new PaymentAllocator.Outstanding(
                    installment.getId(), installment.getAmount(), installment.getPaidAmount()));
        }

        PaymentAllocator.Result result = PaymentAllocator.allocate(payment.getAmount(), candidates);

        List<PaymentAllocation> written = new ArrayList<>(result.allocations().size());
        for (PaymentAllocator.Allocation allocation : result.allocations()) {
            FeeInstallment installment = byId.get(allocation.installmentId());

            installment.applyPayment(allocation.amount());
            installmentRepository.save(installment);

            written.add(allocationRepository.save(
                    new PaymentAllocation(payment, installment, allocation.amount())));
        }

        if (result.unallocated().signum() > 0) {
            // No credit-balance concept exists in the schema; surplus is recorded
            // on the payment but not applied. Logged so it is at least visible.
            log.info("Payment {} has {} unallocated — no outstanding installments left",
                    payment.getId(), result.unallocated());
        }

        return written;
    }

    @Transactional(readOnly = true)
    public Page<PaymentResponse> list(int page, int perPage) {
        Long schoolId = TenantContext.requireSchoolId();
        return paymentRepository.findBySchoolIdOrderByDateDesc(schoolId, PageRequest.of(page, perPage))
                .map(p -> toResponse(p, allocationRepository.findByPaymentId(p.getId())));
    }

    @Transactional(readOnly = true)
    public Page<PaymentResponse> forStudent(Long studentId, int page, int perPage) {
        Long schoolId = TenantContext.requireSchoolId();
        return paymentRepository
                .findBySchoolIdAndStudentIdOrderByDateDesc(schoolId, studentId, PageRequest.of(page, perPage))
                .map(p -> toResponse(p, allocationRepository.findByPaymentId(p.getId())));
    }

    @Transactional(readOnly = true)
    public PaymentResponse get(Long id) {
        Long schoolId = TenantContext.requireSchoolId();
        Payment payment = paymentRepository.findByIdAndSchoolId(id, schoolId)
                .orElseThrow(() -> new ApiExceptions.ResourceNotFound("App\\Models\\Payment", id));
        return toResponse(payment, allocationRepository.findByPaymentId(id));
    }

    // -------------------------------------------------------------------------

    private Student requireStudent(Long id, Long schoolId) {
        Student s = studentRepository.findById(id)
                .orElseThrow(() -> ApiExceptions.Validation.of("student_id", "The selected student id is invalid."));
        if (!s.getSchool().getId().equals(schoolId)) {
            throw ApiExceptions.Validation.of("student_id", "The selected student id is invalid.");
        }
        return s;
    }

    private static PaymentResponse toResponse(Payment p, List<PaymentAllocation> allocations) {
        BigDecimal allocated = allocations.stream()
                .map(PaymentAllocation::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        return new PaymentResponse(
                p.getId(), p.getSchool().getId(),
                p.getStudent().getId(), p.getStudent().getFullName(),
                p.getAmount(),
                p.getMethod() == null ? null : p.getMethod().getValue(),
                p.getDate(),
                p.getStatus() == null ? null : p.getStatus().getValue(),
                p.getTransactionId(), p.getNotes(),
                allocated,
                p.getAmount().subtract(allocated),
                allocations.stream().map(PaymentService::toResponse).toList(),
                p.getCreatedAt(), p.getUpdatedAt());
    }

    private static AllocationResponse toResponse(PaymentAllocation a) {
        FeeInstallment i = a.getInstallment();
        return new AllocationResponse(
                a.getId(), i.getId(),
                i.getComponent() == null ? null : i.getComponent().label(),
                i.getDueDate(), a.getAmount());
    }
}
