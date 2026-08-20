package com.schoolsaavy.fees.service;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.schoolsaavy.academics.repository.ClassStudentRepository;
import com.schoolsaavy.common.tenancy.TenantContext;
import com.schoolsaavy.fees.domain.FeeInstallment;
import com.schoolsaavy.fees.domain.InstallmentStatus;
import com.schoolsaavy.fees.repository.FeeInstallmentRepository;
import com.schoolsaavy.identity.domain.Student;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * One row per student summarising everything they owe — the counterpart of
 * {@code getConsolidatedStudentDues} plus {@code ConsolidatedStudentDueResource}.
 *
 * <p>This is the default shape of {@code GET fee-management/payments/due-installments};
 * passing {@code consolidated=false} or a {@code student_id} returns the flat
 * installment list instead.
 *
 * <h2>A26 / D-033 — overdue_days came out negative</h2>
 * The source computes it as {@code now()->diffInDays($oldestOverdueDate)}. Under
 * Carbon 3 — which Laravel 12 pins — the {@code diffIn*} methods became
 * <strong>signed and fractional</strong>, so for a date in the past, which an
 * overdue date always is, this yields something like {@code -5.234}. A negative,
 * fractional "days overdue" is wrong under any reading, so this emits a positive
 * whole-day count.
 *
 * <p>The source also caches the result for 300s and calls {@code Cache::forget}
 * on the very same key immediately beforehand, making the cache a no-op. Not
 * reproduced; the query is filtered and indexed.
 */
@Service
public class ConsolidatedDuesService {

    private final FeeInstallmentRepository installmentRepository;
    private final ClassStudentRepository enrollmentRepository;

    public ConsolidatedDuesService(FeeInstallmentRepository installmentRepository,
                                   ClassStudentRepository enrollmentRepository) {
        this.installmentRepository = installmentRepository;
        this.enrollmentRepository = enrollmentRepository;
    }

    @JsonPropertyOrder({"student", "fee_summary", "components"})
    public record ConsolidatedDue(
            @JsonProperty("student") StudentRef student,
            @JsonProperty("fee_summary") FeeSummary feeSummary,
            @JsonProperty("components") List<ComponentDue> components
    ) {}

    @JsonPropertyOrder({"id", "name", "class"})
    public record StudentRef(
            @JsonProperty("id") Long id,
            @JsonProperty("name") String name,
            @JsonProperty("class") String className
    ) {}

    @JsonPropertyOrder({"total_overdue_amount", "total_pending_amount", "total_due_amount",
            "overdue_installments_count", "pending_installments_count",
            "next_due_date", "oldest_overdue_date", "overdue_days"})
    public record FeeSummary(
            @JsonProperty("total_overdue_amount") BigDecimal totalOverdueAmount,
            @JsonProperty("total_pending_amount") BigDecimal totalPendingAmount,
            @JsonProperty("total_due_amount") BigDecimal totalDueAmount,
            @JsonProperty("overdue_installments_count") int overdueInstallmentsCount,
            @JsonProperty("pending_installments_count") int pendingInstallmentsCount,
            @JsonProperty("next_due_date") LocalDate nextDueDate,
            @JsonProperty("oldest_overdue_date") LocalDate oldestOverdueDate,
            @JsonProperty("overdue_days") long overdueDays
    ) {}

    @JsonPropertyOrder({"name", "overdue", "pending"})
    public record ComponentDue(
            @JsonProperty("name") String name,
            @JsonProperty("overdue") BigDecimal overdue,
            @JsonProperty("pending") BigDecimal pending
    ) {}

    /**
     * Consolidated dues for the tenant, one entry per student who owes anything.
     *
     * <p>Students come back ordered by id so the result is stable across calls —
     * the source's {@code groupBy} left it at whatever order the driver returned.
     */
    @Transactional(readOnly = true)
    public List<ConsolidatedDue> consolidate(Long classId, Long academicYearId) {
        Long schoolId = TenantContext.requireSchoolId();

        List<FeeInstallment> outstanding =
                installmentRepository.findOutstandingForSchool(schoolId, classId, academicYearId);

        Map<Long, List<FeeInstallment>> byStudent = new LinkedHashMap<>();
        for (FeeInstallment i : outstanding) {
            byStudent.computeIfAbsent(i.getStudentFeePlan().getStudent().getId(),
                    k -> new ArrayList<>()).add(i);
        }

        // One query for every student's class name rather than one per student.
        Map<Long, String> classNames = currentClassNames(byStudent.keySet());

        List<ConsolidatedDue> result = new ArrayList<>(byStudent.size());
        byStudent.values().forEach(installments -> result.add(consolidate(installments, classNames)));
        result.sort(Comparator.comparing(d -> d.student().id()));
        return result;
    }

    /**
     * Current class name per student.
     *
     * <p>A student can hold more than one active enrolment — nothing in the schema
     * prevents it — so the first row wins, matching the ordering the single-student
     * lookup uses.
     */
    private Map<Long, String> currentClassNames(Collection<Long> studentIds) {
        if (studentIds.isEmpty()) {
            return Map.of();
        }
        Map<Long, String> names = new LinkedHashMap<>();
        for (var row : enrollmentRepository.findCurrentClassNames(studentIds)) {
            names.putIfAbsent(row.getStudentId(), row.getClassName());
        }
        return names;
    }

    private static ConsolidatedDue consolidate(List<FeeInstallment> installments,
                                               Map<Long, String> classNames) {
        Student student = installments.get(0).getStudentFeePlan().getStudent();

        BigDecimal overdue = BigDecimal.ZERO;
        BigDecimal pending = BigDecimal.ZERO;
        int overdueCount = 0;
        int pendingCount = 0;
        LocalDate nextDue = null;
        LocalDate oldestOverdue = null;

        // Insertion-ordered so components appear in first-seen order, as in PHP.
        Map<String, BigDecimal[]> components = new LinkedHashMap<>();

        for (FeeInstallment i : installments) {
            BigDecimal remaining = i.outstanding();
            String name = componentName(i);
            BigDecimal[] totals = components.computeIfAbsent(
                    name, k -> new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO});

            if (i.getStatus() == InstallmentStatus.OVERDUE) {
                overdue = overdue.add(remaining);
                overdueCount++;
                totals[0] = totals[0].add(remaining);
                if (oldestOverdue == null || i.getDueDate().isBefore(oldestOverdue)) {
                    oldestOverdue = i.getDueDate();
                }
            } else if (i.getStatus() == InstallmentStatus.PENDING) {
                pending = pending.add(remaining);
                pendingCount++;
                totals[1] = totals[1].add(remaining);
                if (nextDue == null || i.getDueDate().isBefore(nextDue)) {
                    nextDue = i.getDueDate();
                }
            }
        }

        List<ComponentDue> componentDues = new ArrayList<>(components.size());
        components.forEach((name, totals) ->
                componentDues.add(new ComponentDue(name, round(totals[0]), round(totals[1]))));

        // A26: positive whole days, not Carbon 3's signed fraction.
        long overdueDays = oldestOverdue == null
                ? 0
                : Math.max(0, ChronoUnit.DAYS.between(oldestOverdue, LocalDate.now()));

        return new ConsolidatedDue(
                new StudentRef(student.getId(), studentName(student),
                        className(classNames.get(student.getId()))),
                new FeeSummary(
                        round(overdue), round(pending), round(overdue.add(pending)),
                        overdueCount, pendingCount, nextDue, oldestOverdue, overdueDays),
                componentDues);
    }

    /**
     * The component's display name.
     *
     * <p>The source walks four fallbacks before landing on "Unknown Component";
     * {@code FeeStructureComponent.label()} encodes the same precedence, so a blank
     * result here means what it meant there.
     */
    private static String componentName(FeeInstallment i) {
        if (i.getComponent() == null) {
            return "Unknown Component";
        }
        String label = i.getComponent().label();
        return (label == null || label.isBlank()) ? "Unknown Component" : label;
    }

    private static String studentName(Student student) {
        if (student == null) {
            return "Unknown Student";
        }
        String name = student.getFullName();
        return (name == null || name.isBlank()) ? "Unknown Student" : name;
    }

    /** "N/A" rather than null when a student has no active class — as in the source. */
    private static String className(String name) {
        return (name == null || name.isBlank()) ? "N/A" : name;
    }

    private static BigDecimal round(BigDecimal value) {
        return value.setScale(2, RoundingMode.HALF_UP);
    }
}
