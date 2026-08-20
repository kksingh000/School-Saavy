package com.schoolsaavy.common.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Durable job-queue settings, replacing Laravel's {@code database} queue driver.
 *
 * <p>{@code @Async} alone would not be a faithful substitute: the source jobs
 * (notably {@code AllocatePayment}, {@code GenerateStudentFeeInstallments} and
 * {@code ProcessStudentImport}) must survive an application restart and honour
 * {@code $tries}/{@code $backoff}. Work is therefore claimed from a table using
 * {@code SELECT … FOR UPDATE SKIP LOCKED}.
 *
 * @param defaultMaxAttempts matches the source's {@code public $tries = 3}.
 */
@ConfigurationProperties(prefix = "schoolsaavy.queue")
public record QueueProperties(
        boolean enabled,
        long pollIntervalMs,
        int batchSize,
        int workerThreads,
        int defaultMaxAttempts
) {
    public QueueProperties {
        if (pollIntervalMs <= 0) {
            pollIntervalMs = 1000;
        }
        if (batchSize <= 0) {
            batchSize = 10;
        }
        if (workerThreads <= 0) {
            workerThreads = 4;
        }
        if (defaultMaxAttempts <= 0) {
            defaultMaxAttempts = 3;
        }
    }
}
