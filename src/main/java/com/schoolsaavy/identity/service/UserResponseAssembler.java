package com.schoolsaavy.identity.service;

import com.schoolsaavy.identity.api.dto.ProfileDtos;
import com.schoolsaavy.identity.api.dto.UserResponse;
import com.schoolsaavy.identity.domain.ParentProfile;
import com.schoolsaavy.identity.domain.School;
import com.schoolsaavy.identity.domain.SchoolAdmin;
import com.schoolsaavy.identity.domain.SuperAdmin;
import com.schoolsaavy.identity.domain.Teacher;
import com.schoolsaavy.identity.domain.User;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Builds {@link UserResponse} — the Java equivalent of {@code UserResource} and
 * the {@code *Resource} classes it delegates to.
 *
 * <p>MapStruct is not used here: {@code UserResource} dispatches on
 * {@code user_type} to a different resource class per role, applies
 * {@code ?? ''} fallbacks, and conditionally omits keys via {@code when()} /
 * {@code whenLoaded()}. Expressing that as mapper annotations would be less clear
 * than writing it out.
 *
 * <p>Must run inside a transaction: the role profiles are lazy associations.
 */
@Component
public class UserResponseAssembler {

    private final FileUrlBuilder fileUrlBuilder;

    public UserResponseAssembler(FileUrlBuilder fileUrlBuilder) {
        this.fileUrlBuilder = fileUrlBuilder;
    }

    /**
     * Assembles the user object, including its role profile.
     *
     * <p>The {@code profile} key is omitted entirely when the user has no profile
     * row, reproducing {@code $this->when($this->user_type && $this->getProfile(), …)}.
     */
    @Transactional(readOnly = true)
    public UserResponse toResponse(User user) {
        return UserResponse.of(
                user.getId(),
                user.getName(),
                user.getEmail(),
                user.getUserType() != null ? user.getUserType().getValue() : null,
                buildProfile(user));
    }

    private Object buildProfile(User user) {
        if (user.getUserType() == null) {
            return null;
        }
        return switch (user.getUserType()) {
            case SUPER_ADMIN -> toProfile(user.getSuperAdmin());
            case SCHOOL_ADMIN -> toProfile(user.getSchoolAdmin());
            case TEACHER -> toProfile(user.getTeacher(), user);
            case PARENT -> toProfile(user.getParent());
            case STUDENT -> null;   // students have no user row (A13)
        };
    }

    private ProfileDtos.SuperAdminProfile toProfile(SuperAdmin superAdmin) {
        if (superAdmin == null) {
            return null;
        }
        return new ProfileDtos.SuperAdminProfile(
                superAdmin.getId(),
                superAdmin.getPhone(),
                superAdmin.getProfilePhoto(),
                superAdmin.getPermissions(),
                superAdmin.getCreatedAt(),
                superAdmin.getUpdatedAt());
    }

    private ProfileDtos.SchoolAdminProfile toProfile(SchoolAdmin schoolAdmin) {
        if (schoolAdmin == null) {
            return null;
        }
        return new ProfileDtos.SchoolAdminProfile(
                schoolAdmin.getId(),
                schoolAdmin.getPhone(),
                schoolAdmin.getProfilePhoto(),
                schoolAdmin.getPermissions(),
                toSchool(schoolAdmin.getSchool()),
                schoolAdmin.getCreatedAt(),
                schoolAdmin.getUpdatedAt());
    }

    private ProfileDtos.TeacherProfile toProfile(Teacher teacher, User user) {
        if (teacher == null) {
            return null;
        }
        // TeacherResource reads name/email off the linked user with literal
        // fallbacks, and mirrors the USER's is_active rather than the teacher's.
        return new ProfileDtos.TeacherProfile(
                teacher.getId(),
                user.getId(),
                teacher.getEmployeeId(),
                user.getName() != null ? user.getName() : ProfileDtos.TeacherProfile.NO_USER_ACCOUNT,
                user.getEmail() != null ? user.getEmail() : ProfileDtos.TeacherProfile.NO_EMAIL,
                teacher.getPhone(),
                teacher.getDateOfBirth(),
                teacher.getJoiningDate(),
                teacher.getYearsOfExperience(),
                teacher.getGender() != null ? teacher.getGender().getValue() : null,
                teacher.getQualification(),
                teacher.getSpecializations(),
                teacher.getProfilePhoto(),
                fileUrlBuilder.buildFileUrl(teacher.getProfilePhoto()),
                teacher.getAddress(),
                user.isActive(),
                toSchool(teacher.getSchool()),
                teacher.getCreatedAt(),
                teacher.getUpdatedAt());
    }

    private ProfileDtos.ParentProfileResponse toProfile(ParentProfile parent) {
        if (parent == null) {
            return null;
        }
        return new ProfileDtos.ParentProfileResponse(
                parent.getId(),
                parent.getPhone(),
                parent.getAlternatePhone(),
                parent.getGender() != null ? parent.getGender().getValue() : null,
                parent.getOccupation(),
                parent.getProfilePhoto(),
                parent.getAddress(),
                parent.getRelationship(),
                // `students` is whenLoaded; the auth endpoints return the richer
                // ParentChildResponse list at the top level instead.
                null,
                parent.getCreatedAt(),
                parent.getUpdatedAt());
    }

    public ProfileDtos.SchoolResponse toSchool(School school) {
        if (school == null) {
            return null;
        }
        return new ProfileDtos.SchoolResponse(
                school.getId(),
                school.getName(),
                school.getCode(),
                school.getAddress(),
                school.getPhone(),
                school.getEmail(),
                school.getWebsite(),
                school.getLogo(),
                school.isActive(),
                school.getCreatedAt(),
                school.getUpdatedAt());
    }
}
