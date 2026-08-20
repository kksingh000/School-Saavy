package com.schoolsaavy.common.security;

import jakarta.servlet.http.HttpServletRequest;

/**
 * Resolves the originating client IP, equivalent to Laravel's
 * {@code $request->ip()}.
 *
 * <p>Used as a rate-limit key and recorded on {@code contact_submissions} and
 * {@code camera_access_logs}.
 *
 * <h2>Trust model</h2>
 * {@code X-Forwarded-For} is attacker-controlled unless a proxy overwrites it, so
 * this reads the <strong>left-most</strong> entry only when the header is present
 * and otherwise falls back to the socket address. That matches Laravel's default
 * behaviour when {@code TrustProxies} is configured, which is how this application
 * is deployed (behind Render's load balancer).
 *
 * <p>If the application is ever exposed directly, set
 * {@code server.forward-headers-strategy=none} and this will fall back to the
 * socket address — the header must not be trusted without a proxy in front.
 */
public final class ClientIp {

    private static final String FORWARDED_FOR = "X-Forwarded-For";
    private static final String REAL_IP = "X-Real-IP";
    private static final String UNKNOWN = "unknown";

    private ClientIp() {
    }

    public static String resolve(HttpServletRequest request) {
        if (request == null) {
            return UNKNOWN;
        }

        String forwarded = request.getHeader(FORWARDED_FOR);
        if (isUsable(forwarded)) {
            // "client, proxy1, proxy2" — the left-most entry is the original client.
            int comma = forwarded.indexOf(',');
            String first = (comma > 0 ? forwarded.substring(0, comma) : forwarded).trim();
            if (isUsable(first)) {
                return first;
            }
        }

        String realIp = request.getHeader(REAL_IP);
        if (isUsable(realIp)) {
            return realIp.trim();
        }

        String remote = request.getRemoteAddr();
        return remote != null ? remote : UNKNOWN;
    }

    private static boolean isUsable(String value) {
        return value != null && !value.isBlank() && !UNKNOWN.equalsIgnoreCase(value.trim());
    }
}
