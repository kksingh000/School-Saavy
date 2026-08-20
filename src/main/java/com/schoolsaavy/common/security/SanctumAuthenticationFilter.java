package com.schoolsaavy.common.security;

import com.schoolsaavy.common.tenancy.TenantContext;
import com.schoolsaavy.identity.domain.PersonalAccessToken;
import com.schoolsaavy.identity.domain.User;
import com.schoolsaavy.identity.repository.UserRepository;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Optional;

/**
 * Authenticates requests bearing a Sanctum personal access token — the
 * replacement for Laravel's {@code auth:sanctum} guard.
 *
 * <p>On success it populates both the {@link SecurityContextHolder} and
 * {@link TenantContext}, so the two can never disagree about who the caller is or
 * which school they belong to.
 *
 * <p>The filter is intentionally permissive: an absent or invalid token leaves
 * the context empty and lets the chain continue. Rejection is
 * {@code SecurityConfig}'s job, so that public routes ({@code /api/auth/login},
 * {@code /api/contact/submit}, the media-server callback) still work.
 */
@Component
public class SanctumAuthenticationFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(SanctumAuthenticationFilter.class);

    private static final String AUTHORIZATION_HEADER = "Authorization";
    private static final String BEARER_PREFIX = "Bearer ";

    private final SanctumTokenService tokenService;
    private final UserRepository userRepository;
    private final TenantResolver tenantResolver;

    public SanctumAuthenticationFilter(SanctumTokenService tokenService,
                                       UserRepository userRepository,
                                       TenantResolver tenantResolver) {
        this.tokenService = tokenService;
        this.userRepository = userRepository;
        this.tenantResolver = tenantResolver;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        try {
            extractBearerToken(request)
                    .flatMap(tokenService::authenticate)
                    .ifPresent(token -> establishContext(request, token));

            filterChain.doFilter(request, response);
        } finally {
            // Threads are pooled (or virtual and reused by the container's
            // executor); leaking tenant scope across requests would be a
            // cross-tenant data leak, so this must always run.
            TenantContext.clear();
            SecurityContextHolder.clearContext();
        }
    }

    private void establishContext(HttpServletRequest request, PersonalAccessToken token) {
        Optional<User> maybeUser = userRepository.findById(token.getTokenableId());
        if (maybeUser.isEmpty()) {
            // Token row outlived its user (hard-deleted, or soft-deleted and thus
            // filtered by @SQLRestriction). Treat as unauthenticated.
            log.debug("Token {} references missing user {}", token.getId(), token.getTokenableId());
            return;
        }

        User user = maybeUser.get();

        // AuthService re-checks is_active on both login and refresh; enforcing it
        // here too means deactivating a user takes effect immediately rather than
        // when their token happens to expire.
        if (!user.isActive()) {
            log.debug("Rejecting token {} for inactive user {}", token.getId(), user.getId());
            return;
        }

        TenantContext.Scope scope = tenantResolver.resolveScope(user.getId(), user.getUserType());
        TenantContext.set(scope);

        AuthenticatedUser principal = new AuthenticatedUser(
                user.getId(),
                user.getName(),
                user.getEmail(),
                user.getUserType(),
                user.isActive(),
                token.getId(),
                scope.schoolId(),
                scope.academicYearId(),
                scope.academicYearLabel());

        UsernamePasswordAuthenticationToken authentication =
                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities());
        authentication.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
        SecurityContextHolder.getContext().setAuthentication(authentication);

        tokenService.touch(token.getId());
    }

    private Optional<String> extractBearerToken(HttpServletRequest request) {
        String header = request.getHeader(AUTHORIZATION_HEADER);
        if (header == null || !header.startsWith(BEARER_PREFIX)) {
            return Optional.empty();
        }
        String value = header.substring(BEARER_PREFIX.length()).trim();
        return value.isEmpty() ? Optional.empty() : Optional.of(value);
    }
}
