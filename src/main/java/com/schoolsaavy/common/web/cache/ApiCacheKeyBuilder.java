package com.schoolsaavy.common.web.cache;

import com.schoolsaavy.common.security.AuthenticatedUser;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Builds response-cache keys, reproducing
 * {@code ApiCacheMiddleware::generateCacheKey()}.
 *
 * <p>Shape: {@code api_cache:<md5(url)>:<METHOD>[:user_<id>][:school_<id>][:role_<type>][:params_<md5>]}
 *
 * <p>MD5 is kept because it is what the source uses and the value is a cache key,
 * not a security token — collisions here cost a stale hit, not a vulnerability.
 * Swapping it for SHA-256 would invalidate every warm entry at cutover for no
 * benefit.
 */
@Component
public class ApiCacheKeyBuilder {

    private static final String PREFIX = "api_cache";

    /**
     * Query parameters excluded from the key.
     *
     * <p>{@code _} is jQuery's cache-buster; the rest are conventional. Verbatim
     * from {@code getRelevantQueryParams()}.
     */
    private static final Set<String> COMMON_EXCLUDES = Set.of("_", "timestamp", "cache_bust", "v");

    /**
     * @param request the inbound request
     * @param config  the endpoint's cache settings
     * @return a fully-qualified cache key
     */
    public String build(HttpServletRequest request, ApiCache config) {
        List<String> parts = new ArrayList<>();
        parts.add(PREFIX);
        parts.add(md5(fullUrl(request)));
        parts.add(request.getMethod());

        AuthenticatedUser principal = currentPrincipal();

        if (config.varyByUser() && principal != null) {
            parts.add("user_" + principal.userId());
        }

        // The source keys on the school_id the middleware merged into the request.
        // Here it comes from the principal instead, which is the same value but
        // cannot be influenced by the caller (D-004).
        if (config.varyBySchool() && principal != null && principal.schoolId() != null) {
            parts.add("school_" + principal.schoolId());
        }

        if (config.varyByRole() && principal != null && principal.userType() != null) {
            parts.add("role_" + principal.userType().getValue());
        }

        Map<String, String> params = relevantQueryParams(request);
        if (!params.isEmpty()) {
            parts.add("params_" + md5(params.toString()));
        }

        return String.join(":", parts);
    }

    /**
     * Query parameters that affect the key, minus the common cache-busters,
     * sorted so ordering in the URL does not change the key.
     */
    private static Map<String, String> relevantQueryParams(HttpServletRequest request) {
        // TreeMap reproduces PHP's ksort().
        Map<String, String> params = new TreeMap<>();
        request.getParameterMap().forEach((key, values) -> {
            if (!COMMON_EXCLUDES.contains(key) && values != null && values.length > 0) {
                params.put(key, values[0]);
            }
        });
        return params;
    }

    /** {@code $request->url()} — the URL without its query string. */
    private static String fullUrl(HttpServletRequest request) {
        StringBuffer url = request.getRequestURL();
        return url == null ? request.getRequestURI() : url.toString();
    }

    private static AuthenticatedUser currentPrincipal() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof AuthenticatedUser user) {
            return user;
        }
        return null;
    }

    private static String md5(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("MD5");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("MD5 unavailable", e);
        }
    }
}
