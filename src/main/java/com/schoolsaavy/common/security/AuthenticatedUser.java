package com.schoolsaavy.common.security;

import com.schoolsaavy.identity.domain.UserType;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

import java.util.Collection;
import java.util.List;

/**
 * The authenticated principal.
 *
 * <p>Deliberately a detached value object rather than the {@code User} entity:
 * the principal outlives the persistence context, and holding a managed entity
 * (with lazy associations) in the {@code SecurityContext} invites
 * {@code LazyInitializationException} on any later access.
 *
 * <p>Carries the resolved tenant so that authorization and
 * {@link com.schoolsaavy.common.tenancy.TenantContext} share a single resolution
 * performed once per request.
 *
 * @param tokenId  id of the {@code personal_access_tokens} row that authenticated
 *                 this request — needed by logout, which revokes only the current token
 * @param schoolId resolved tenant; {@code null} for super admins, who are not
 *                 school-scoped
 */
public record AuthenticatedUser(
        Long userId,
        String name,
        String email,
        UserType userType,
        boolean active,
        Long tokenId,
        Long schoolId,
        Long academicYearId,
        String academicYearLabel
) implements UserDetails {

    /**
     * Authorities are derived solely from {@code user_type}.
     *
     * <p>The {@code permissions} JSON columns on {@code school_admins} and
     * {@code super_admins} are never read anywhere in the PHP application, so
     * they grant nothing here either — mirroring the source rather than inventing
     * a permission model that was never enforced.
     */
    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        return List.of(new SimpleGrantedAuthority(userType.authority()));
    }

    /**
     * Not available on the principal — password verification happens once, in the
     * login service, and the hash is never carried into the security context.
     */
    @Override
    public String getPassword() {
        return null;
    }

    @Override
    public String getUsername() {
        return email;
    }

    /**
     * Reflects {@code users.is_active}, which {@code AuthService::login} rejects
     * with "Your account is inactive." An inactive account is also re-checked on
     * refresh.
     */
    @Override
    public boolean isEnabled() {
        return active;
    }

    @Override
    public boolean isAccountNonExpired() {
        return true;
    }

    @Override
    public boolean isAccountNonLocked() {
        return true;
    }

    @Override
    public boolean isCredentialsNonExpired() {
        return true;
    }

    public boolean isSuperAdmin() {
        return userType == UserType.SUPER_ADMIN;
    }
}
