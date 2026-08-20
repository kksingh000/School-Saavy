package com.schoolsaavy.common.security;

import com.schoolsaavy.common.exception.ApiExceptions;
import com.schoolsaavy.identity.repository.SchoolRepository;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * Rejects requests from members of a deactivated school — the replacement for the
 * {@code school.status} middleware ({@code CheckSchoolStatus}).
 *
 * <p>Reproduces all four branches of the PHP implementation, in order:
 * <ol>
 *   <li>super admins are exempt (they belong to no school);</li>
 *   <li>unauthenticated callers get 401 {@code "Authentication required."};</li>
 *   <li>a user with <strong>no</strong> school gets 403
 *       {@code "No school associated with your account. Please contact support."};</li>
 *   <li>a user whose school is inactive gets 403 with
 *       {@code error_code: SCHOOL_DEACTIVATED} — a code mobile clients branch on to
 *       show a specific screen.</li>
 * </ol>
 *
 * <p>Note the asymmetry with login: {@code AuthService::login} only rejects when a
 * school exists <em>and</em> is inactive, so a user with no school can obtain a
 * token and is then blocked here on their next request. That split is preserved.
 */
@Component
public class SchoolStatusInterceptor implements HandlerInterceptor {

    private final SchoolRepository schoolRepository;

    public SchoolStatusInterceptor(SchoolRepository schoolRepository) {
        this.schoolRepository = schoolRepository;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();

        if (authentication == null || !(authentication.getPrincipal() instanceof AuthenticatedUser principal)) {
            throw new ApiExceptions.Unauthenticated("Authentication required.");
        }

        // Super admins are not school-scoped.
        if (principal.isSuperAdmin()) {
            return true;
        }

        Long schoolId = principal.schoolId();
        if (schoolId == null) {
            throw new ApiExceptions.Forbidden(
                    "No school associated with your account. Please contact support.");
        }

        boolean active = schoolRepository.findById(schoolId)
                .map(school -> school.isActive())
                .orElse(false);

        if (!active) {
            throw new ApiExceptions.SchoolDeactivated();
        }

        return true;
    }
}
