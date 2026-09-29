package com.schoolsaavy.common.web.health;

import com.schoolsaavy.common.config.JacksonConfig;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.sql.DataSource;
import java.sql.Connection;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * {@code GET /api/health} — the liveness endpoint defined as a closure in
 * {@code routes/api.php}.
 *
 * <p>Reproduces the original payload shape, including the per-check durations and
 * the memory reading the PHP version reports. Two fields necessarily differ:
 * <ul>
 *   <li>{@code server} reads {@code "Spring Boot"} rather than {@code "OpenSwoole"};</li>
 *   <li>{@code memory} reports JVM heap usage rather than {@code memory_get_usage()}.</li>
 * </ul>
 * Both are diagnostics rather than contract, and reporting the PHP runtime's name
 * from a Java process would be actively misleading.
 *
 * <p>Public and unauthenticated, as in the source. Actuator's
 * {@code /actuator/health} is also available and is what container probes should
 * use; this endpoint exists so existing monitoring keeps working.
 */
@RestController
@Tag(name = "Health")
public class HealthController {

    private static final String CONNECTED = "connected";
    private static final String NOT_CONNECTED = "not connected";

    /** Redis was never configured, as opposed to configured and unreachable. */
    private static final String NOT_CONFIGURED = "not configured";

    private final DataSource dataSource;

    /**
     * A65: resolved lazily.
     *
     * <p>This was a hard constructor dependency, which meant the health endpoint
     * itself could not be created without Redis — so an application deployed
     * without it failed to start, and the endpoint a load balancer uses to find
     * out <em>why</em> was the one that would not come up. A health check must be
     * the most robust thing in the application, not the most fragile.
     */
    private final ObjectProvider<StringRedisTemplate> redisProvider;

    public HealthController(DataSource dataSource,
                            ObjectProvider<StringRedisTemplate> redisProvider) {
        this.dataSource = dataSource;
        this.redisProvider = redisProvider;
    }

    @GetMapping("/api/health")
    @Operation(summary = "Liveness check with database and Redis status")
    public ResponseEntity<Map<String, Object>> health() {
        long start = System.nanoTime();
        boolean healthy = true;

        String redisStatus;
        StringRedisTemplate redis = redisProvider.getIfAvailable();

        if (redis == null) {
            // Distinct from "down": nothing was configured, so nothing is
            // broken. Reported rather than silently omitted, and it does not
            // mark the application unhealthy — an operator running without a
            // cache has made that choice deliberately.
            redisStatus = NOT_CONFIGURED;
        } else {
            try {
                // The lightest round-trip that proves the connection is usable.
                redis.getConnectionFactory().getConnection().ping();
                redisStatus = CONNECTED;
            } catch (RuntimeException e) {
                // Configured but unreachable — that *is* a fault.
                redisStatus = NOT_CONNECTED;
                healthy = false;
            }
        }
        long afterRedis = System.nanoTime();

        String dbStatus = NOT_CONNECTED;
        try (Connection connection = dataSource.getConnection()) {
            // isValid() round-trips to the server; isClosed() would not.
            if (connection.isValid(2)) {
                dbStatus = CONNECTED;
            } else {
                healthy = false;
            }
        } catch (Exception e) {
            healthy = false;
        }
        long afterDb = System.nanoTime();

        Runtime runtime = Runtime.getRuntime();
        long usedBytes = runtime.totalMemory() - runtime.freeMemory();

        // Insertion-ordered to match the PHP array's key order.
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", healthy ? "ok" : "error");
        body.put("message", "API is running");
        body.put("redis", redisStatus);
        body.put("database", dbStatus);
        body.put("timestamp", JacksonConfig.LARAVEL_TIMESTAMP.format(Instant.now().atOffset(ZoneOffset.UTC)));
        body.put("version", "1.0.0");
        body.put("server", "Spring Boot");
        body.put("redis_duration", millis(start, afterRedis));
        // The source measures both durations from the same start, so db_duration
        // is cumulative rather than the DB check alone. Preserved.
        body.put("db_duration", millis(start, afterDb));
        body.put("memory", String.format("%.2f MB", usedBytes / 1024.0 / 1024.0));

        // The source always returns 200, even when a dependency is down; the body
        // carries the real status. Container probes should use /actuator/health.
        return ResponseEntity.ok(body);
    }

    private static String millis(long fromNanos, long toNanos) {
        return String.format("%.2f ms", (toNanos - fromNanos) / 1_000_000.0);
    }
}
