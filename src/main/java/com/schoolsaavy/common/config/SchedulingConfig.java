package com.schoolsaavy.common.config;

import net.javacrumbs.shedlock.core.LockProvider;
import net.javacrumbs.shedlock.provider.jdbctemplate.JdbcTemplateLockProvider;
import net.javacrumbs.shedlock.provider.redis.spring.RedisLockProvider;
import net.javacrumbs.shedlock.spring.annotation.EnableSchedulerLock;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;

/**
 * Distributed locking for scheduled jobs.
 *
 * <p>Every one of the seven scheduled commands in {@code routes/console.php}
 * carries {@code ->withoutOverlapping()}. Laravel implements that with a cache
 * lock; with multiple application instances behind a load balancer, a plain
 * {@code @Scheduled} would instead fire each job once <em>per instance</em> —
 * sending every parent N copies of a fee reminder.
 *
 * <h2>Two providers, in order of preference</h2>
 * <b>Redis</b> when it is available: the lock is a single key with a TTL, and it
 * keeps scheduler contention off the primary database.
 *
 * <p><b>The {@code shedlock} table</b> otherwise. {@code V2} has always created
 * it, and the previous version of this comment described it as "available as a
 * fallback if Redis is ever dropped" — but nothing implemented that fallback, so
 * the application simply refused to start without Redis (<b>A65</b>). It is a
 * real fallback now.
 *
 * @see com.schoolsaavy.attendance.service.LowAttendanceChecker
 */
@Configuration
@EnableSchedulerLock(defaultLockAtMostFor = "PT30M")
public class SchedulingConfig {

    @Bean
    @ConditionalOnBean(RedisConnectionFactory.class)
    public LockProvider redisLockProvider(RedisConnectionFactory connectionFactory,
                                          @Value("${CACHE_PREFIX:schoolsaavy}") String prefix) {
        // Namespaced so two deployments sharing a Redis instance do not block
        // each other's schedulers.
        return new RedisLockProvider(connectionFactory, prefix + ":shedlock");
    }

    /**
     * The database fallback, created only when no Redis provider was.
     *
     * <p>Correct but slower: every lock acquisition becomes a row-level write to
     * the primary database, which is precisely the contention Redis was chosen
     * to avoid. Adequate for a single instance or a small deployment; Redis
     * remains the right answer at scale.
     */
    @Bean
    @ConditionalOnMissingBean(LockProvider.class)
    public LockProvider jdbcLockProvider(DataSource dataSource) {
        return new JdbcTemplateLockProvider(
                JdbcTemplateLockProvider.Configuration.builder()
                        .withJdbcTemplate(new JdbcTemplate(dataSource))
                        .withTableName("shedlock")
                        // Lock timestamps come from the database clock, not from
                        // each application server's: two instances in different
                        // zones would otherwise disagree about when a lock expires.
                        .usingDbTime()
                        .build());
    }
}
