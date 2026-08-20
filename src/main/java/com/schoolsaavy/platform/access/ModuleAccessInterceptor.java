package com.schoolsaavy.platform.access;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.schoolsaavy.common.tenancy.TenantContext;
import com.schoolsaavy.platform.repository.SchoolModuleRepository;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * Enforces {@link RequireModule}: a school must hold an active subscription to a
 * module before its endpoints will answer.
 *
 * <p>Emits the source's exact refusal — HTTP 403 with
 * {@code {"status":"error","message":"...","code":"MODULE_ACCESS_DENIED"}}. That
 * {@code code} key appears on no other error in the API, and clients switch on it
 * to show an upgrade prompt, so it is reproduced rather than folded into the
 * standard error envelope.
 *
 * <h2>A18 — subscriptions never expire</h2>
 * The check is on {@code status = 'active'} alone. {@code school_modules} carries
 * an {@code expires_at} column that nothing consults, so a lapsed subscription
 * keeps working until someone flips the status by hand. Preserved: honouring
 * {@code expires_at} here would cut off schools that are currently being served,
 * which is a business decision, not a migration one. Recorded as A18.
 */
@Component
public class ModuleAccessInterceptor implements HandlerInterceptor {

    private static final String DENIED_MESSAGE =
            "Module not activated for your school. Please contact administration.";

    private final SchoolModuleRepository schoolModuleRepository;
    private final ObjectMapper objectMapper;

    public ModuleAccessInterceptor(SchoolModuleRepository schoolModuleRepository,
                                   ObjectMapper objectMapper) {
        this.schoolModuleRepository = schoolModuleRepository;
        this.objectMapper = objectMapper;
    }

    /** The refusal body — note the {@code code} key, unique to this error. */
    @JsonInclude(JsonInclude.Include.ALWAYS)
    @JsonPropertyOrder({"status", "message", "code"})
    record ModuleAccessDenied(
            @JsonProperty("status") String status,
            @JsonProperty("message") String message,
            @JsonProperty("code") String code
    ) {
        static ModuleAccessDenied instance() {
            return new ModuleAccessDenied("error", DENIED_MESSAGE, "MODULE_ACCESS_DENIED");
        }
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response,
                             Object handler) throws Exception {
        if (!(handler instanceof HandlerMethod method)) {
            return true;
        }

        // Method-level wins over class-level, so a handler can require a different
        // module than the controller it sits in.
        RequireModule required = AnnotatedElementUtils.findMergedAnnotation(
                method.getMethod(), RequireModule.class);
        if (required == null) {
            required = AnnotatedElementUtils.findMergedAnnotation(
                    method.getBeanType(), RequireModule.class);
        }
        if (required == null) {
            return true;
        }

        Long schoolId = TenantContext.schoolId();
        if (schoolId != null && schoolModuleRepository.hasActiveModule(schoolId, required.value())) {
            return true;
        }

        // No school on the principal is the source's `!$school` branch, which
        // returns the same 403 rather than a 401.
        deny(response);
        return false;
    }

    private void deny(HttpServletResponse response) throws Exception {
        response.setStatus(HttpStatus.FORBIDDEN.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        objectMapper.writeValue(response.getWriter(), ModuleAccessDenied.instance());
    }
}
