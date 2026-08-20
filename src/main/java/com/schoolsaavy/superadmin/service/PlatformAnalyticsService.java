package com.schoolsaavy.superadmin.service;

import com.schoolsaavy.superadmin.repository.PlatformAnalyticsQuery;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Platform-wide analytics for the super-admin.
 *
 * <p>Cross-tenant by design — these are the numbers the platform operator sees
 * about every school at once. Reachable only behind {@code hasRole('SUPER_ADMIN')}.
 *
 * <h2>What is deliberately absent</h2>
 * No endpoint here returns an individual student's or parent's record. Platform
 * analytics answers "how many" and "which schools", not "which child" — a super
 * admin has a legitimate need for the former and none for the latter, and the
 * distinction is easier to keep if the queries simply cannot produce it.
 */
@Service
public class PlatformAnalyticsService {

    /** Months of history the growth chart covers. */
    private static final int GROWTH_MONTHS = 12;

    /** How many schools the "top performing" list returns. */
    private static final int TOP_SCHOOL_LIMIT = 10;

    private final PlatformAnalyticsQuery query;

    public PlatformAnalyticsService(PlatformAnalyticsQuery query) {
        this.query = query;
    }

    /** Headline platform counts. */
    @Transactional(readOnly = true)
    public Map<String, Object> platformOverview() {
        var totals = query.platformTotals();

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("total_schools", orZero(totals.getTotalSchools()));
        payload.put("active_schools", orZero(totals.getActiveSchools()));
        payload.put("total_students", orZero(totals.getTotalStudents()));
        payload.put("total_teachers", orZero(totals.getTotalTeachers()));
        payload.put("total_parents", orZero(totals.getTotalParents()));
        payload.put("total_module_subscriptions", orZero(totals.getActiveSubscriptions()));
        return payload;
    }

    /**
     * Per-school size and subscription counts.
     *
     * <p>Sorted by student count descending — the operator's usual question is
     * which schools are largest.
     */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> schoolAnalytics() {
        List<Map<String, Object>> rows = new ArrayList<>();

        for (var row : query.perSchoolTotals()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("school_id", row.getSchoolId());
            item.put("school_name", row.getSchoolName());
            item.put("is_active", Boolean.TRUE.equals(row.getActive()));
            item.put("students", orZero(row.getStudents()));
            item.put("teachers", orZero(row.getTeachers()));
            item.put("classes", orZero(row.getClasses()));
            item.put("active_modules", orZero(row.getActiveModules()));
            rows.add(item);
        }
        return rows;
    }

    /** One school's counts, for the detail drill-down. */
    @Transactional(readOnly = true)
    public Map<String, Object> schoolDetail(Long schoolId) {
        return schoolAnalytics().stream()
                .filter(row -> schoolId.equals(row.get("school_id")))
                .findFirst()
                .orElseThrow(() -> new com.schoolsaavy.common.exception.ApiExceptions
                        .ResourceNotFound("App\\Models\\School", schoolId));
    }

    /**
     * How many schools hold each module.
     *
     * <p>The commercial question behind the catalogue: which modules are actually
     * being paid for. Includes modules with zero subscribers — a module nobody
     * wants is exactly what this report should surface.
     */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> moduleUsage() {
        List<Map<String, Object>> rows = new ArrayList<>();

        for (var row : query.moduleAdoption()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("module_id", row.getModuleId());
            item.put("name", row.getName());
            item.put("slug", row.getSlug());
            item.put("is_active", Boolean.TRUE.equals(row.getModuleActive()));
            item.put("subscribing_schools", orZero(row.getSubscribers()));
            rows.add(item);
        }
        return rows;
    }

    /** Storage and file counts across the platform. */
    @Transactional(readOnly = true)
    public Map<String, Object> mediaStatistics() {
        var totals = query.mediaTotals();

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("total_albums", orZero(totals.getAlbums()));
        payload.put("total_photos", orZero(totals.getPhotos()));
        payload.put("total_videos", orZero(totals.getVideos()));
        payload.put("storage_used_bytes", orZero(totals.getStorageBytes()));
        return payload;
    }

    /**
     * New users per month over the last year.
     *
     * <p>Every month in the window appears, including those with no signups — a
     * growth chart that omits quiet months overstates the trend.
     */
    @Transactional(readOnly = true)
    public Map<String, Object> userGrowth() {
        LocalDate to = LocalDate.now();
        LocalDate from = to.withDayOfMonth(1).minusMonths(GROWTH_MONTHS - 1L);

        Map<String, Long> byMonth = new LinkedHashMap<>();
        for (int i = 0; i < GROWTH_MONTHS; i++) {
            LocalDate month = from.plusMonths(i);
            byMonth.put(String.format("%04d-%02d", month.getYear(), month.getMonthValue()), 0L);
        }

        query.userSignupsByMonth(from.atStartOfDay().toInstant(java.time.ZoneOffset.UTC))
                .forEach(row -> byMonth.merge(row.getMonth(), orZero(row.getTotal()), Long::sum));

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("months", new ArrayList<>(byMonth.keySet()));
        payload.put("new_users", new ArrayList<>(byMonth.values()));
        payload.put("total", byMonth.values().stream().mapToLong(Long::longValue).sum());
        return payload;
    }

    /**
     * Schools ranked by mean assessment percentage.
     *
     * <p>"Top performing" is a loaded phrase for a metric this crude — it is the
     * mean of stored assessment percentages, which says as much about how a school
     * marks as about how its children do. The figure is reported with the sample
     * size beside it so the caller can see what it rests on.
     */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> topSchools() {
        List<Map<String, Object>> rows = new ArrayList<>();

        for (var row : query.schoolsByAssessmentAverage()) {
            if (rows.size() >= TOP_SCHOOL_LIMIT) {
                break;
            }
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("school_id", row.getSchoolId());
            item.put("school_name", row.getSchoolName());
            item.put("average_percentage", row.getAveragePercentage());
            // Without this, a school with three results outranks one with three
            // thousand and the reader cannot tell.
            item.put("results_counted", orZero(row.getResultCount()));
            rows.add(item);
        }
        return rows;
    }

    private static long orZero(Long value) {
        return value == null ? 0L : value;
    }
}
