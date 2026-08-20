package com.schoolsaavy.dashboard.service;

import com.schoolsaavy.common.exception.ApiExceptions;
import com.schoolsaavy.common.tenancy.TenantContext;
import com.schoolsaavy.communication.repository.EventRepository;
import com.schoolsaavy.dashboard.repository.DashboardQuery;
import com.schoolsaavy.identity.domain.School;
import com.schoolsaavy.identity.repository.SchoolRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The school administrator's dashboard.
 *
 * <p>Ports {@code DashboardController::getSchoolAdminDashboard()}. Every figure is
 * an aggregate query; the source runs ten blocks through {@code Concurrency::run()},
 * forking PHP processes to run the same expensive per-row work in parallel.
 * Aggregating removes the cost rather than distributing it.
 *
 * <h2>Chart shapes are preserved exactly</h2>
 * Each block returns {@code {chart_data: {...}, summary: {...}}} or
 * {@code {labels, data}} as the source does, because the admin UI binds to those
 * keys directly.
 */
@Service
public class DashboardService {

    /** Days of attendance history the graph covers — the source's window. */
    private static final int ATTENDANCE_DAYS = 30;

    /** Months of fee history the collection chart covers. */
    private static final int FEE_MONTHS = 6;

    /** How many upcoming events the dashboard lists. */
    private static final int UPCOMING_EVENT_LIMIT = 5;

    private final DashboardQuery query;
    private final SchoolRepository schools;
    private final EventRepository events;

    public DashboardService(DashboardQuery query, SchoolRepository schools, EventRepository events) {
        this.query = query;
        this.schools = schools;
        this.events = events;
    }

    /**
     * The whole admin dashboard.
     *
     * <p>Assembled in one place rather than ten parallel closures: each part is now
     * a single aggregate, so the sequential cost is a handful of indexed queries.
     */
    @Transactional(readOnly = true)
    public Map<String, Object> schoolAdminDashboard() {
        Long schoolId = TenantContext.requireSchoolId();

        School school = schools.findById(schoolId)
                .orElseThrow(() -> new ApiExceptions.ResourceNotFound("School not found"));

        var counts = query.schoolCounts(schoolId);
        var todayAttendance = query.attendanceOn(schoolId, LocalDate.now());
        BigDecimal pendingFees = orZero(query.pendingFees(schoolId));

        Map<String, Object> schoolInfo = new LinkedHashMap<>();
        schoolInfo.put("name", school.getName());
        schoolInfo.put("code", school.getCode());
        schoolInfo.put("total_students", orZero(counts.getTotalStudents()));
        schoolInfo.put("total_teachers", orZero(counts.getTotalTeachers()));
        schoolInfo.put("total_classes", orZero(counts.getTotalClasses()));
        schoolInfo.put("active_modules", orZero(counts.getActiveModules()));

        Map<String, Object> quickStats = new LinkedHashMap<>();
        quickStats.put("present_today", orZero(todayAttendance.getPresent()));
        quickStats.put("absent_today", orZero(todayAttendance.getAbsent()));
        quickStats.put("pending_fees", pendingFees);
        quickStats.put("active_modules", orZero(counts.getActiveModules()));

        Map<String, Object> analytics = new LinkedHashMap<>();
        analytics.put("attendance_graph", attendanceGraph());
        analytics.put("fee_collection", feeCollection());
        analytics.put("performance_analytics", performanceAnalytics(null));
        analytics.put("class_distribution", classDistribution());
        analytics.put("assignment_statistics", assignmentStatistics());

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("school_info", schoolInfo);
        payload.put("quick_stats", quickStats);
        payload.put("upcoming_events", upcomingEvents());
        payload.put("analytics", analytics);
        return payload;
    }

    // --- individual blocks ---------------------------------------------------

    /**
     * Daily attendance over the last 30 days.
     *
     * <p>Every date in the range appears, including days with no attendance
     * recorded — a chart whose x-axis skips weekends and holidays misleads about
     * the shape of the trend. The database returns only days that have rows; the
     * gaps are filled here.
     */
    @Transactional(readOnly = true)
    public Map<String, Object> attendanceGraph() {
        Long schoolId = TenantContext.requireSchoolId();

        LocalDate to = LocalDate.now();
        LocalDate from = to.minusDays(ATTENDANCE_DAYS - 1L);

        Map<LocalDate, DashboardQuery.DailyAttendance> byDate = new HashMap<>();
        query.attendanceBetween(schoolId, from, to)
                .forEach(row -> byDate.put(row.getDate(), row));

        List<String> dates = new ArrayList<>(ATTENDANCE_DAYS);
        List<Long> present = new ArrayList<>(ATTENDANCE_DAYS);
        List<Long> absent = new ArrayList<>(ATTENDANCE_DAYS);

        long totalPresent = 0;
        long totalAbsent = 0;

        for (LocalDate date = from; !date.isAfter(to); date = date.plusDays(1)) {
            var row = byDate.get(date);
            long dayPresent = row == null ? 0 : orZero(row.getPresent());
            long dayAbsent = row == null ? 0 : orZero(row.getAbsent());

            dates.add(date.toString());
            present.add(dayPresent);
            absent.add(dayAbsent);
            totalPresent += dayPresent;
            totalAbsent += dayAbsent;
        }

        Map<String, Object> chartData = new LinkedHashMap<>();
        chartData.put("dates", dates);
        chartData.put("present", present);
        chartData.put("absent", absent);

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("total_present", totalPresent);
        summary.put("total_absent", totalAbsent);
        summary.put("average_attendance_rate", percentage(totalPresent, totalPresent + totalAbsent));
        summary.put("days_covered", ATTENDANCE_DAYS);

        return chart(chartData, summary);
    }

    /** Fees collected against fees owed, by month. */
    @Transactional(readOnly = true)
    public Map<String, Object> feeCollection() {
        Long schoolId = TenantContext.requireSchoolId();

        LocalDate to = LocalDate.now().withDayOfMonth(1).plusMonths(1).minusDays(1);
        LocalDate from = to.withDayOfMonth(1).minusMonths(FEE_MONTHS - 1L);

        List<String> months = new ArrayList<>();
        List<BigDecimal> collected = new ArrayList<>();
        List<BigDecimal> pending = new ArrayList<>();

        BigDecimal totalCollected = BigDecimal.ZERO;
        BigDecimal totalPending = BigDecimal.ZERO;

        for (var row : query.feesByMonth(schoolId, from, to)) {
            months.add(row.getMonth());
            BigDecimal monthCollected = orZero(row.getCollected());
            BigDecimal monthPending = orZero(row.getPending());

            collected.add(monthCollected);
            pending.add(monthPending);
            totalCollected = totalCollected.add(monthCollected);
            totalPending = totalPending.add(monthPending);
        }

        Map<String, Object> chartData = new LinkedHashMap<>();
        chartData.put("months", months);
        chartData.put("collected", collected);
        chartData.put("pending", pending);

        BigDecimal billed = totalCollected.add(totalPending);

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("total_collected", totalCollected);
        summary.put("total_pending", totalPending);
        summary.put("collection_rate", percentage(totalCollected, billed));
        summary.put("months_covered", months.size());

        return chart(chartData, summary);
    }

    /** Mean assessment percentage by class and by subject. */
    @Transactional(readOnly = true)
    public Map<String, Object> performanceAnalytics(Long academicYearId) {
        Long schoolId = TenantContext.requireSchoolId();

        var byClass = query.performanceByClass(schoolId, academicYearId);
        var bySubject = query.performanceBySubject(schoolId, academicYearId);

        Map<String, Object> classPerformance = new LinkedHashMap<>();
        classPerformance.put("labels", byClass.stream().map(DashboardQuery.LabelledValue::getLabel).toList());
        classPerformance.put("data", byClass.stream().map(r -> orZero(r.getValue())).toList());

        Map<String, Object> subjectPerformance = new LinkedHashMap<>();
        subjectPerformance.put("labels", bySubject.stream().map(DashboardQuery.LabelledValue::getLabel).toList());
        subjectPerformance.put("data", bySubject.stream().map(r -> orZero(r.getValue())).toList());

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("classes_assessed", byClass.size());
        summary.put("subjects_assessed", bySubject.size());
        summary.put("school_average", mean(byClass.stream().map(r -> orZero(r.getValue())).toList()));

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("class_performance", classPerformance);
        payload.put("subject_performance", subjectPerformance);
        payload.put("summary", summary);
        return payload;
    }

    /**
     * Student headcount per class.
     *
     * <p>Includes classes with no students — a class standing empty is exactly
     * what an administrator wants the distribution chart to show.
     */
    @Transactional(readOnly = true)
    public Map<String, Object> classDistribution() {
        Long schoolId = TenantContext.requireSchoolId();
        var rows = query.classDistribution(schoolId);

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("labels", rows.stream().map(DashboardQuery.LabelledCount::getLabel).toList());
        payload.put("data", rows.stream().map(r -> orZero(r.getTotal())).toList());
        // The source ships a hard-coded colour array. Colour is a presentation
        // choice and belongs in the client, so it is not reproduced.
        return payload;
    }

    /** Assignment and submission counts by status. */
    @Transactional(readOnly = true)
    public Map<String, Object> assignmentStatistics() {
        Long schoolId = TenantContext.requireSchoolId();

        var assignments = query.assignmentsByStatus(schoolId);
        var submissions = query.submissionsByStatus(schoolId);

        Map<String, Object> assignmentStatus = new LinkedHashMap<>();
        assignmentStatus.put("labels", assignments.stream()
                .map(DashboardQuery.LabelledCount::getLabel).toList());
        assignmentStatus.put("data", assignments.stream().map(r -> orZero(r.getTotal())).toList());

        Map<String, Object> submissionStatus = new LinkedHashMap<>();
        submissionStatus.put("labels", submissions.stream()
                .map(DashboardQuery.LabelledCount::getLabel).toList());
        submissionStatus.put("data", submissions.stream().map(r -> orZero(r.getTotal())).toList());

        long totalAssignments = assignments.stream().mapToLong(r -> orZero(r.getTotal())).sum();
        long totalSubmissions = submissions.stream().mapToLong(r -> orZero(r.getTotal())).sum();

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("total_assignments", totalAssignments);
        summary.put("total_submissions", totalSubmissions);

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("assignment_status", assignmentStatus);
        payload.put("submission_status", submissionStatus);
        payload.put("summary", summary);
        return payload;
    }

    /** The next few published events. */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> upcomingEvents() {
        Long schoolId = TenantContext.requireSchoolId();

        return events.findUpcoming(schoolId, LocalDate.now(), null, null).stream()
                .limit(UPCOMING_EVENT_LIMIT)
                .map(event -> {
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("id", event.getId());
                    item.put("title", event.getTitle());
                    item.put("type", event.getType() == null ? null : event.getType().getValue());
                    item.put("event_date", event.getEventDate());
                    item.put("start_time", event.getStartTime());
                    item.put("location", event.getLocation());
                    return item;
                })
                .toList();
    }

    // --- helpers -------------------------------------------------------------

    private static Map<String, Object> chart(Map<String, Object> chartData,
                                             Map<String, Object> summary) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("chart_data", chartData);
        payload.put("summary", summary);
        return payload;
    }

    /**
     * A percentage to two places.
     *
     * <p>A zero denominator yields {@code 0.0} rather than dividing — a school with
     * no attendance recorded has not achieved 0% attendance, but reporting a number
     * beats reporting a crash, and the accompanying totals make it unambiguous.
     */
    private static double percentage(long part, long whole) {
        if (whole == 0) {
            return 0.0;
        }
        return Math.round((part * 10000.0) / whole) / 100.0;
    }

    private static double percentage(BigDecimal part, BigDecimal whole) {
        if (whole == null || whole.signum() == 0) {
            return 0.0;
        }
        return part.multiply(new BigDecimal("100"))
                .divide(whole, 2, java.math.RoundingMode.HALF_UP)
                .doubleValue();
    }

    private static BigDecimal mean(List<BigDecimal> values) {
        if (values.isEmpty()) {
            return BigDecimal.ZERO;
        }
        return values.stream().reduce(BigDecimal.ZERO, BigDecimal::add)
                .divide(new BigDecimal(values.size()), 2, java.math.RoundingMode.HALF_UP);
    }

    private static long orZero(Long value) {
        return value == null ? 0L : value;
    }

    private static BigDecimal orZero(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }
}
