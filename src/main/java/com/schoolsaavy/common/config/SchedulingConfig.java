package com.schoolsaavy.common.config;

import net.javacrumbs.shedlock.core.LockProvider;
import net.javacrumbs.shedlock.provider.redis.spring.RedisLockProvider;
import net.javacrumbs.shedlock.spring.annotation.EnableSchedulerLock;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;

/**
 * Distributed locking for scheduled jobs.
 *
 * <p>Every one of the seven scheduled commands in {@code routes/console.php}
 * carries {@code ->withoutOverlapping()}. Laravel implements that with a cache
 * lock; with multiple application instances behind a load balancer, a plain
 * {@code @Scheduled} would instead fire each job once <em>per instance</em> —
 * sending every parent N copies of a fee reminder.
 *
 * <p>{@code @SchedulerLock} restores single-execution semantics. Redis backs the
 * lock rather than the {@code shedlock} table, because Redis is already a hard
 * dependency for the response cache and this keeps scheduler contention off the
 * primary database. The table created by {@code V2} remains available as a
 * fallback if Redis is ever dropped.
 *
 * @see com.schoolsaavy.attendance.service.LowAttendanceChecker
 */
@Configuration
@EnableSchedulerLock(defaultLockAtMostFor = "PT30M")
public class SchedulingConfig {

    @Bean
    public LockProvider lockProvider(RedisConnectionFactory connectionFactory,
                                     @Value("${CACHE_PREFIX:schoolsaavy}") String prefix) {
        // Namespaced so two deployments sharing a Redis instance do not block
        // each other's schedulers.
        return new RedisLockProvider(connectionFactory, prefix + ":shedlock");
    }
}
