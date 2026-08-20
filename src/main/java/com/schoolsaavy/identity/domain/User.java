package com.schoolsaavy.identity.domain;

import com.schoolsaavy.common.persistence.EnumConverters;
import com.schoolsaavy.common.persistence.SoftDeletableEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import org.hibernate.annotations.SQLDelete;
import org.hibernate.annotations.SQLRestriction;

import java.time.Instant;

/**
 * {@code users} — the credential record. Domain detail lives in the per-role
 * profile tables ({@code school_admins}, {@code teachers}, {@code parents}, …),
 * each 1:1 with this row.
 *
 * <p>Mirrors Laravel's {@code App\Models\User}, including its {@code SoftDeletes}
 * trait. {@code password} holds a bcrypt hash Laravel wrote with a {@code $2y$}
 * prefix, which Spring Security's {@code BCryptPasswordEncoder} verifies
 * unchanged — no user needs to reset (D-002).
 *
 * <p>There is deliberately no {@code student} association: {@code students} has no
 * {@code user_id} column, so the {@link UserType#STUDENT} role cannot
 * authenticate (A13 / D-018). Laravel's {@code User::student()} declares
 * {@code hasOne(Student::class)}, which would require that column and therefore
 * never resolves.
 */
@Entity
@Table(name = "users")
@SQLDelete(sql = "UPDATE users SET deleted_at = CURRENT_TIMESTAMP WHERE id = ?")
@SQLRestriction("deleted_at IS NULL")
public class User extends SoftDeletableEntity {

    @Column(name = "name", nullable = false)
    private String name;

    @Column(name = "email", nullable = false, unique = true)
    private String email;

    @Convert(converter = EnumConverters.UserTypeConverter.class)
    @Column(name = "user_type", nullable = false)
    private UserType userType;

    @Column(name = "is_active", nullable = false)
    private boolean active = true;

    @Column(name = "email_verified_at")
    private Instant emailVerifiedAt;

    @Column(name = "password", nullable = false)
    private String password;

    @Column(name = "remember_token", length = 100)
    private String rememberToken;

    // --- Profile associations (1:1, lazy) ------------------------------------
    // mappedBy points at the owning side's `user` field; the FK lives on the
    // profile table, matching Eloquent's hasOne.

    @OneToOne(mappedBy = "user", fetch = FetchType.LAZY)
    private SuperAdmin superAdmin;

    @OneToOne(mappedBy = "user", fetch = FetchType.LAZY)
    private SchoolAdmin schoolAdmin;

    @OneToOne(mappedBy = "user", fetch = FetchType.LAZY)
    private Teacher teacher;

    @OneToOne(mappedBy = "user", fetch = FetchType.LAZY)
    private ParentProfile parent;

    protected User() {
        // JPA
    }

    public User(String name, String email, UserType userType, String password) {
        this.name = name;
        this.email = email;
        this.userType = userType;
        this.password = password;
        this.active = true;
    }

    /**
     * The role-specific profile for this user, or {@code null}.
     *
     * <p>Equivalent to {@code UserResource::getProfile()}. Touching the returned
     * association initialises a lazy proxy, so callers must be inside a
     * transaction or have fetched the profile eagerly.
     */
    public Object profile() {
        if (userType == null) {
            return null;
        }
        return switch (userType) {
            case SUPER_ADMIN -> superAdmin;
            case SCHOOL_ADMIN -> schoolAdmin;
            case TEACHER -> teacher;
            case PARENT -> parent;
            case STUDENT -> null;   // unreachable: students have no user row
        };
    }

    // --- accessors -----------------------------------------------------------

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }

    public UserType getUserType() { return userType; }
    public void setUserType(UserType userType) { this.userType = userType; }

    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }

    public Instant getEmailVerifiedAt() { return emailVerifiedAt; }
    public void setEmailVerifiedAt(Instant emailVerifiedAt) { this.emailVerifiedAt = emailVerifiedAt; }

    public String getPassword() { return password; }
    public void setPassword(String password) { this.password = password; }

    public String getRememberToken() { return rememberToken; }
    public void setRememberToken(String rememberToken) { this.rememberToken = rememberToken; }

    public SuperAdmin getSuperAdmin() { return superAdmin; }
    public SchoolAdmin getSchoolAdmin() { return schoolAdmin; }
    public Teacher getTeacher() { return teacher; }
    public ParentProfile getParent() { return parent; }
}
