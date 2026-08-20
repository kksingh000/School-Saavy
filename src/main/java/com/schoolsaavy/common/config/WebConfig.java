package com.schoolsaavy.common.config;

import com.schoolsaavy.common.security.SchoolStatusInterceptor;
import com.schoolsaavy.common.web.cache.ApiCacheInterceptor;
import com.schoolsaavy.platform.access.ModuleAccessInterceptor;
import com.schoolsaavy.platform.web.ActivityTrackingInterceptor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.List;

/**
 * MVC configuration: CORS and the interceptors that replace Laravel's
 * route-group middleware.
 */
@Configuration
public class WebConfig implements WebMvcConfigurer {

    /**
     * Route groups that do <strong>not</strong> carry {@code school.status} in the
     * PHP route files, and so must be excluded from the interceptor.
     *
     * <p>Derived by reading every {@code Route::middleware([...])} group across the
     * eight route files. Expressed as exclusions rather than inclusions because
     * the middleware is applied to the large majority of routes — {@code admin.php}
     * alone accounts for 270 of them — so an allow-list would be long and would
     * silently omit newly added routes.
     *
     * <ul>
     *   <li>{@code /api/auth/**} — pre-authentication, plus {@code me} / {@code check}</li>
     *   <li>{@code /api/profile/**}, {@code /api/device/**} — {@code auth:sanctum} only</li>
     *   <li>{@code /api/contact/**} — public</li>
     *   <li>{@code /api/media/**}, {@code /api/camera/**} — {@code inject.school} without {@code school.status}</li>
     *   <li>{@code /api/activity-logs/**} — {@code auth:sanctum} + {@code inject.school}</li>
     *   <li>{@code /api/super-admin/**} — {@code super.admin}; not school-scoped</li>
     * </ul>
     */
    private static final List<String> SCHOOL_STATUS_EXCLUSIONS = List.of(
            "/api/auth/**",
            "/api/profile/**",
            "/api/contact/**",
            "/api/device/**",
            "/api/media/**",
            "/api/camera/**",
            "/api/activity-logs/**",
            "/api/super-admin/**",
            "/api/health",
            "/up",
            "/actuator/**",
            "/v3/api-docs/**",
            "/swagger-ui/**",
            "/swagger-ui.html");

    private final CorsProperties corsProperties;
    private final SchoolStatusInterceptor schoolStatusInterceptor;
    private final ActivityTrackingInterceptor activityTrackingInterceptor;
    private final ApiCacheInterceptor apiCacheInterceptor;
    private final ModuleAccessInterceptor moduleAccessInterceptor;

    public WebConfig(CorsProperties corsProperties,
                     SchoolStatusInterceptor schoolStatusInterceptor,
                     ActivityTrackingInterceptor activityTrackingInterceptor,
                     ApiCacheInterceptor apiCacheInterceptor,
                     ModuleAccessInterceptor moduleAccessInterceptor) {
        this.corsProperties = corsProperties;
        this.schoolStatusInterceptor = schoolStatusInterceptor;
        this.activityTrackingInterceptor = activityTrackingInterceptor;
        this.apiCacheInterceptor = apiCacheInterceptor;
        this.moduleAccessInterceptor = moduleAccessInterceptor;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(schoolStatusInterceptor)
                .addPathPatterns("/api/**")
                .excludePathPatterns(SCHOOL_STATUS_EXCLUSIONS);

        // track.activity is appended to ALL API routes in bootstrap/app.php, so
        // this deliberately has no exclusions — the interceptor decides what to
        // record (2xx state-changing requests from authenticated users only).
        registry.addInterceptor(activityTrackingInterceptor)
                .addPathPatterns("/api/**");

        // Response cache. Opt-in per endpoint via @ApiCache, so a broad path
        // pattern is safe — the interceptor no-ops on unannotated handlers.
        registry.addInterceptor(apiCacheInterceptor)
                .addPathPatterns("/api/**");

        // Module subscription gate. Opt-in via @RequireModule, so like the cache
        // interceptor it no-ops on handlers that do not declare one.
        registry.addInterceptor(moduleAccessInterceptor)
                .addPathPatterns("/api/**");
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration config = new CorsConfiguration();

        // The CORS spec forbids pairing a literal "*" origin with credentials.
        // When credentials are enabled we fall back to origin *patterns*, which
        // echo the request origin back and remain spec-compliant.
        if (corsProperties.allowCredentials()) {
            config.setAllowedOriginPatterns(corsProperties.allowedOrigins());
            config.setAllowCredentials(true);
        } else {
            config.setAllowedOrigins(corsProperties.allowedOrigins());
            config.setAllowCredentials(false);
        }

        config.setAllowedMethods(corsProperties.allowedMethods());
        config.setAllowedHeaders(corsProperties.allowedHeaders());
        config.setMaxAge(corsProperties.maxAge());
        // Cache-debug headers the PHP middleware emitted must stay readable by
        // browser clients, which otherwise only see the CORS-safelisted set.
        config.setExposedHeaders(List.of("X-Cache-Status", "X-Cache-Key", "X-Cached-At"));

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return source;
    }
}
