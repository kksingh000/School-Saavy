-- =============================================================================
-- V2 — Runtime tables required by the Spring application
-- =============================================================================
-- PURELY ADDITIVE. Creates two new tables and touches nothing that already
-- exists, so it is safe to apply to a live production database (Rule 7).
--
--   job_queue   — durable replacement for Laravel's `jobs` table. A separate
--                 table is used rather than reusing `jobs` so that a Laravel
--                 worker and a Spring worker can run side by side during a
--                 phased cutover without competing for the same rows.
--   shedlock    — distributed lock backing @SchedulerLock, reproducing
--                 Laravel's Schedule::...->withoutOverlapping() across
--                 multiple application instances.
-- =============================================================================

CREATE TABLE `job_queue` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `queue` VARCHAR(64) NOT NULL DEFAULT 'default',
  `job_type` VARCHAR(191) NOT NULL COMMENT 'Logical handler name, e.g. ALLOCATE_PAYMENT',
  `payload` JSON NOT NULL,
  `status` ENUM('PENDING','RESERVED','COMPLETED','FAILED') NOT NULL DEFAULT 'PENDING',
  `attempts` INT NOT NULL DEFAULT 0,
  `max_attempts` INT NOT NULL DEFAULT 3,
  `available_at` DATETIME(6) NOT NULL,
  `reserved_at` DATETIME(6) NULL DEFAULT NULL,
  `reserved_by` VARCHAR(191) NULL DEFAULT NULL COMMENT 'Worker instance id, for stuck-job recovery',
  `completed_at` DATETIME(6) NULL DEFAULT NULL,
  `failed_at` DATETIME(6) NULL DEFAULT NULL,
  `last_error` TEXT NULL,
  -- Idempotency guard: prevents the retry-double-allocation defect (A11).
  `idempotency_key` VARCHAR(191) NULL DEFAULT NULL,
  `created_at` DATETIME(6) NOT NULL,
  `updated_at` DATETIME(6) NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `job_queue_idempotency_key_unique` (`idempotency_key`),
  KEY `job_queue_dispatch_idx` (`status`,`queue`,`available_at`),
  KEY `job_queue_reserved_idx` (`status`,`reserved_at`),
  KEY `job_queue_type_idx` (`job_type`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `shedlock` (
  `name` VARCHAR(64) NOT NULL,
  `lock_until` TIMESTAMP(3) NOT NULL,
  `locked_at` TIMESTAMP(3) NOT NULL,
  `locked_by` VARCHAR(255) NOT NULL,
  PRIMARY KEY (`name`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
