package com.schoolsaavy.common.tenancy;

import com.schoolsaavy.common.exception.ApiExceptions;

/**
 * Ambient tenant scope for the current request or background job.
 *
 * <h2>Why this replaces {@code InjectSchoolData}</h2>
 * The PHP middleware resolved {@code school_id} and the current
 * {@code academic_year_id} and then <em>merged them into the request payload</em>:
 *
 * <pre>{@code
 * $request->merge([
 *     'school_id'        => $schoolId,
 *     'academic_year_id' => $currentAcademicYearId,
 *     'created_by'       => $user->id,
 * ]);
 * }</pre>
 *
 * Services then read tenancy back off the request
 * ({@code $this->request->input('school_id')}). That had two consequences:
 * tenancy travelled through client-controlled space, and any route that omitted
 * the middleware silently resolved {@code school_id} to {@code null} and queried
 * across <em>all</em> tenants.
 *
 * <p>Here the values are derived solely from the authenticated principal and are
 * never readable from — or overridable by — the request body. A client-supplied
 * {@code school_id} is ignored. This is strictly stronger than the source
 * behaviour and changes nothing for a correct client (Phase 7: "do not weaken
 * existing security").
 *
 * <h2>Propagation</h2>
 * Backed by a {@link ThreadLocal}. Web requests are populated by
 * {@code TenantContextFilter} and cleared in a {@code finally} block. Background
 * jobs and {@code @Async} work must call {@link #set} explicitly — context is
 * intentionally <em>not</em> inherited, so a job can never accidentally run under
 * whichever tenant happened to enqueue it.
 */
public final class TenantContext {

    /**
     * Resolved tenant scope.
     *
     * @param schoolId       tenant id; {@code null} for super-admin, who is not scoped to a school
     * @param academicYearId current academic year for the school, if one is set
     * @param academicYearLabel human-readable label, e.g. {@code "2025-26"}
     * @param userId         authenticated user id, used where the source wrote {@code created_by}
     */
    public record Scope(Long schoolId, Long academicYearId, String academicYearLabel, Long userId) {

        public static Scope empty() {
            return new Scope(null, null, null, null);
        }
    }

    private static final ThreadLocal<Scope> CURRENT = new ThreadLocal<>();

    private TenantContext() {
    }

    public static void set(Scope scope) {
        CURRENT.set(scope);
    }

    public static void clear() {
        CURRENT.remove();
    }

    /** The current scope, or an empty scope when none is bound. Never null. */
    public static Scope current() {
        Scope scope = CURRENT.get();
        return scope != null ? scope : Scope.empty();
    }

    public static boolean isBound() {
        return CURRENT.get() != null;
    }

    /**
     * The current tenant id, or {@code null}. Prefer {@link #requireSchoolId()}
     * anywhere a school-scoped query is about to run.
     */
    public static Long schoolId() {
        return current().schoolId();
    }

    /**
     * The current tenant id, failing loudly when absent.
     *
     * <p>This is the guard the PHP source lacked: there, a missing
     * {@code school_id} produced {@code WHERE school_id IS NULL} and leaked
     * across tenants rather than raising.
     */
    public static Long requireSchoolId() {
        Long id = current().schoolId();
        if (id == null) {
            throw new ApiExceptions.MissingTenantContext();
        }
        return id;
    }

    public static Long academicYearId() {
        return current().academicYearId();
    }

    public static String academicYearLabel() {
        return current().academicYearLabel();
    }

    public static Long userId() {
        return current().userId();
    }

    /** Runs {@code action} under {@code scope}, restoring the previous scope afterwards. */
    public static void runAs(Scope scope, Runnable action) {
        Scope previous = CURRENT.get();
        try {
            CURRENT.set(scope);
            action.run();
        } finally {
            if (previous != null) {
                CURRENT.set(previous);
            } else {
                CURRENT.remove();
            }
        }
    }
}
