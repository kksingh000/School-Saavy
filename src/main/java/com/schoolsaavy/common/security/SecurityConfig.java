package com.schoolsaavy.common.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.schoolsaavy.common.config.AuthProperties;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfigurationSource;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * HTTP security, reproducing the route-group middleware stacks declared across
 * the eight PHP route files.
 *
 * <p>Notable properties carried over from the source:
 * <ul>
 *   <li><strong>Stateless.</strong> The API authenticates purely by bearer token;
 *       Laravel's {@code sessions} table is unused.</li>
 *   <li><strong>No CSRF.</strong> There are no cookie-authenticated state-changing
 *       routes, so CSRF protection would only break token clients.</li>
 *   <li><strong>Errors are JSON.</strong> The {@code ForceJsonResponse} middleware
 *       set {@code Accept: application/json} on every request specifically to stop
 *       Laravel redirecting unauthenticated callers to a login page; the entry
 *       point below writes {@code {"message":"Unauthenticated."}} instead.</li>
 * </ul>
 */
@Configuration
@EnableMethodSecurity   // enables @PreAuthorize, used for the per-role route groups
public class SecurityConfig {

    private final SanctumAuthenticationFilter sanctumFilter;
    private final CorsConfigurationSource corsConfigurationSource;
    private final AuthProperties authProperties;
    private final ObjectMapper objectMapper;

    public SecurityConfig(SanctumAuthenticationFilter sanctumFilter,
                          CorsConfigurationSource corsConfigurationSource,
                          AuthProperties authProperties,
                          ObjectMapper objectMapper) {
        this.sanctumFilter = sanctumFilter;
        this.corsConfigurationSource = corsConfigurationSource;
        this.authProperties = authProperties;
        this.objectMapper = objectMapper;
    }

    /**
     * bcrypt at the configured strength.
     *
     * <p>Spring's implementation verifies {@code $2a$}, {@code $2b$} and
     * {@code $2y$} interchangeably, so hashes Laravel wrote (always {@code $2y$})
     * validate unchanged and no user needs to reset (D-002). Strength stays at 12
     * to match {@code BCRYPT_ROUNDS}, keeping newly written hashes
     * indistinguishable from the existing ones.
     */
    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder(authProperties.bcryptRounds());
    }

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        http
                .cors(cors -> cors.configurationSource(corsConfigurationSource))
                .csrf(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .sessionManagement(session ->
                        session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))

                .authorizeHttpRequests(auth -> auth
                        // --- Public: infrastructure -------------------------------
                        .requestMatchers("/api/health", "/up").permitAll()
                        .requestMatchers("/actuator/health/**", "/actuator/info").permitAll()
                        .requestMatchers("/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").permitAll()

                        // --- Public: authentication -------------------------------
                        // 'refresh' is public by design: it accepts an EXPIRED token
                        // and mints a new one, so it cannot sit behind the guard.
                        .requestMatchers("/api/auth/login", "/api/auth/refresh").permitAll()
                        .requestMatchers("/api/auth/password/**").permitAll()

                        // --- Public: contact form ---------------------------------
                        .requestMatchers("/api/contact/form-token", "/api/contact/submit").permitAll()

                        // --- Public: media-server callback ------------------------
                        // Called by the Node.js RTMP server, which authenticates with
                        // the shared HMAC secret rather than a user token. Verified
                        // inside the controller (Module 8).
                        .requestMatchers("/api/media/validate-stream").permitAll()

                        // --- Public: token-scoped camera stream -------------------
                        .requestMatchers("/api/camera/stream/*").permitAll()

                        // --- Role-scoped groups -----------------------------------
                        // Everything else is authenticated; finer-grained role rules
                        // live on the controllers as @PreAuthorize, mirroring the
                        // per-group middleware in the PHP route files.
                        .anyRequest().authenticated())

                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint(this::writeUnauthenticated)
                        .accessDeniedHandler(this::writeAccessDenied))

                .addFilterBefore(sanctumFilter, UsernamePasswordAuthenticationFilter.class);

        return http.build();
    }

    /** {@code {"message": "Unauthenticated."}} — Laravel's 401 body. */
    private void writeUnauthenticated(jakarta.servlet.http.HttpServletRequest request,
                                      HttpServletResponse response,
                                      org.springframework.security.core.AuthenticationException ex)
            throws java.io.IOException {
        writeJson(response, HttpStatus.UNAUTHORIZED, Map.of("message", "Unauthenticated."));
    }

    /**
     * {@code {"success": false, "message": "..."}} — the shape the PHP
     * {@code CheckUserType} middleware returns on a role mismatch.
     */
    private void writeAccessDenied(jakarta.servlet.http.HttpServletRequest request,
                                   HttpServletResponse response,
                                   org.springframework.security.access.AccessDeniedException ex)
            throws java.io.IOException {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("success", false);
        body.put("message", "Access denied.");
        writeJson(response, HttpStatus.FORBIDDEN, body);
    }

    private void writeJson(HttpServletResponse response, HttpStatus status, Map<String, ?> body)
            throws java.io.IOException {
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        objectMapper.writeValue(response.getOutputStream(), body);
    }
}
