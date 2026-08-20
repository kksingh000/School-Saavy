package com.schoolsaavy.common.security;

import com.schoolsaavy.academics.domain.AcademicYear;
import com.schoolsaavy.academics.repository.AcademicYearRepository;
import com.schoolsaavy.common.tenancy.TenantContext;
import com.schoolsaavy.identity.domain.User;
import com.schoolsaavy.identity.domain.UserType;
import com.schoolsaavy.identity.repository.ParentProfileRepository;
import com.schoolsaavy.identity.repository.ParentStudentRepository;
import com.schoolsaavy.identity.repository.SchoolAdminRepository;
import com.schoolsaavy.identity.repository.TeacherRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

/**
 * Resolves a user's tenant scope — the replacement for the PHP
 * {@code InjectSchoolData} middleware.
 *
 * <p>The source resolved {@code school_id} with this expression, repeated
 * near-identically in {@code AuthService}, {@code InjectSchoolData},
 * {@code CheckSchoolStatus} and {@code User::getSchoolId()}:
 *
 * <pre>{@code
 * match ($user->user_type) {
 *     'school_admin' => $user->schoolAdmin?->school_id,
 *     'teacher'      => $user->teacher?->school_id,
 *     'parent'       => $user->parent?->students?->first()?->school_id,
 *     'student'      => $user->student?->school_id,
 *     'super_admin'  => null,
 * };
 * }</pre>
 *
 * <p>Consolidated here so there is exactly one implementation. Crucially, the
 * result is bound to {@link TenantContext} rather than merged into the request
 * payload, so it can no longer be reached — or influenced — by the client (D-004).
 */
@Service
public class TenantResolver {

    private final SchoolAdminRepository schoolAdminRepository;
    private final TeacherRepository teacherRepository;
    private final ParentProfileRepository parentProfileRepository;
    private final ParentStudentRepository parentStudentRepository;
    private final AcademicYearRepository academicYearRepository;

    public TenantResolver(SchoolAdminRepository schoolAdminRepository,
                          TeacherRepository teacherRepository,
                          ParentProfileRepository parentProfileRepository,
                          ParentStudentRepository parentStudentRepository,
                          AcademicYearRepository academicYearRepository) {
        this.schoolAdminRepository = schoolAdminRepository;
        this.teacherRepository = teacherRepository;
        this.parentProfileRepository = parentProfileRepository;
        this.parentStudentRepository = parentStudentRepository;
        this.academicYearRepository = academicYearRepository;
    }

    /**
     * The school this user belongs to, or empty for a super admin (or for a user
     * whose profile row is missing).
     */
    @Transactional(readOnly = true)
    public Optional<Long> resolveSchoolId(Long userId, UserType userType) {
        if (userType == null) {
            return Optional.empty();
        }
        return switch (userType) {
            case SUPER_ADMIN -> Optional.empty();       // not school-scoped
            case SCHOOL_ADMIN -> schoolAdminRepository.findByUserId(userId)
                    .map(admin -> admin.getSchool().getId());
            case TEACHER -> teacherRepository.findByUserId(userId)
                    .map(teacher -> teacher.getSchool().getId());
            // Parents have no school_id of their own; it comes from their first child.
            case PARENT -> parentProfileRepository.findByUserId(userId)
                    .flatMap(parent -> parentStudentRepository.findFirstSchoolIdByParentId(parent.getId()));
            // Students cannot authenticate (A13), so this branch is unreachable in
            // practice; returning empty keeps the match exhaustive.
            case STUDENT -> Optional.empty();
        };
    }

    /**
     * Builds the full tenant scope for a request, including the school's current
     * academic year.
     */
    @Transactional(readOnly = true)
    public TenantContext.Scope resolveScope(Long userId, UserType userType) {
        Long schoolId = resolveSchoolId(userId, userType).orElse(null);

        if (schoolId == null) {
            return new TenantContext.Scope(null, null, null, userId);
        }

        Optional<AcademicYear> currentYear =
                academicYearRepository.findCurrentActiveForSchool(schoolId);

        return new TenantContext.Scope(
                schoolId,
                currentYear.map(AcademicYear::getId).orElse(null),
                currentYear.map(AcademicYear::getYearLabel).orElse(null),
                userId);
    }

    /** Convenience overload for callers that already hold the entity. */
    @Transactional(readOnly = true)
    public TenantContext.Scope resolveScope(User user) {
        return resolveScope(user.getId(), user.getUserType());
    }
}
