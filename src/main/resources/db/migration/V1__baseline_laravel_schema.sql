-- =============================================================================
-- V1 — Baseline of the existing SchoolSaavy Laravel schema
-- =============================================================================
-- This file reproduces the FINAL state of all 92 Laravel migrations, with every
-- subsequent ALTER already folded in (enum widenings, added columns, dropped
-- constraints). It is the schema Hibernate validates against.
--
-- IMPORTANT — Rule 7 (preserve existing data):
--   `spring.flyway.baseline-on-migrate=true` with `baseline-version=1` means
--   that on an ALREADY-MIGRATED production database this script is NEVER
--   executed; Flyway simply stamps the schema as being at version 1. It runs
--   only against a fresh database (local dev, CI, Testcontainers).
--   Nothing here drops or rewrites existing data.
--
-- Conventions mirror Laravel's MySQL grammar so that Hibernate validation
-- passes identically against a Laravel-created database and a Flyway-created one:
--   id()          -> BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY
--   foreignId()   -> BIGINT UNSIGNED
--   string()      -> VARCHAR(255)
--   boolean()     -> TINYINT(1)
--   timestamps()  -> created_at/updated_at TIMESTAMP NULL
--   softDeletes() -> deleted_at TIMESTAMP NULL
--   Constraint names follow Laravel's {table}_{columns}_{type} pattern.
-- =============================================================================

SET FOREIGN_KEY_CHECKS = 0;

-- =============================================================================
-- Framework / infrastructure tables
-- =============================================================================

CREATE TABLE `users` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `name` VARCHAR(255) NOT NULL,
  `email` VARCHAR(255) NOT NULL,
  -- 'admin' was migrated to 'school_admin' and removed from the enum
  -- by 2025_08_20_182413. 'student' exists but is unusable (see A13).
  `user_type` ENUM('super_admin','school_admin','teacher','parent','student') NOT NULL,
  `is_active` TINYINT(1) NOT NULL DEFAULT 1,
  `email_verified_at` TIMESTAMP NULL DEFAULT NULL,
  `password` VARCHAR(255) NOT NULL,
  `remember_token` VARCHAR(100) NULL DEFAULT NULL,
  `created_at` TIMESTAMP NULL DEFAULT NULL,
  `updated_at` TIMESTAMP NULL DEFAULT NULL,
  `deleted_at` TIMESTAMP NULL DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `users_email_unique` (`email`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `password_reset_tokens` (
  `email` VARCHAR(255) NOT NULL,
  `token` VARCHAR(255) NOT NULL,
  `created_at` TIMESTAMP NULL DEFAULT NULL,
  PRIMARY KEY (`email`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- Legacy duplicate of the above, created by 2024_01_01_000007. Unused.
CREATE TABLE `password_resets` (
  `email` VARCHAR(255) NOT NULL,
  `token` VARCHAR(255) NOT NULL,
  `created_at` TIMESTAMP NULL DEFAULT NULL,
  KEY `password_resets_email_index` (`email`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `sessions` (
  `id` VARCHAR(255) NOT NULL,
  `user_id` BIGINT UNSIGNED NULL DEFAULT NULL,
  `ip_address` VARCHAR(45) NULL DEFAULT NULL,
  `user_agent` TEXT NULL,
  `payload` LONGTEXT NOT NULL,
  `last_activity` INT NOT NULL,
  PRIMARY KEY (`id`),
  KEY `sessions_user_id_index` (`user_id`),
  KEY `sessions_last_activity_index` (`last_activity`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `cache` (
  `key` VARCHAR(255) NOT NULL,
  `value` MEDIUMTEXT NOT NULL,
  `expiration` INT NOT NULL,
  PRIMARY KEY (`key`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `cache_locks` (
  `key` VARCHAR(255) NOT NULL,
  `owner` VARCHAR(255) NOT NULL,
  `expiration` INT NOT NULL,
  PRIMARY KEY (`key`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `jobs` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `queue` VARCHAR(255) NOT NULL,
  `payload` LONGTEXT NOT NULL,
  `attempts` TINYINT UNSIGNED NOT NULL,
  `reserved_at` INT UNSIGNED NULL DEFAULT NULL,
  `available_at` INT UNSIGNED NOT NULL,
  `created_at` INT UNSIGNED NOT NULL,
  PRIMARY KEY (`id`),
  KEY `jobs_queue_index` (`queue`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `job_batches` (
  `id` VARCHAR(255) NOT NULL,
  `name` VARCHAR(255) NOT NULL,
  `total_jobs` INT NOT NULL,
  `pending_jobs` INT NOT NULL,
  `failed_jobs` INT NOT NULL,
  `failed_job_ids` LONGTEXT NOT NULL,
  `options` MEDIUMTEXT NULL,
  `cancelled_at` INT NULL DEFAULT NULL,
  `created_at` INT NOT NULL,
  `finished_at` INT NULL DEFAULT NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `failed_jobs` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `uuid` VARCHAR(255) NOT NULL,
  `connection` TEXT NOT NULL,
  `queue` TEXT NOT NULL,
  `payload` LONGTEXT NOT NULL,
  `exception` LONGTEXT NOT NULL,
  `failed_at` TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `failed_jobs_uuid_unique` (`uuid`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- Sanctum. `token` stores SHA-256(plaintext secret). The Spring implementation
-- reuses this table verbatim so existing issued tokens remain valid.
CREATE TABLE `personal_access_tokens` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `tokenable_type` VARCHAR(255) NOT NULL,
  `tokenable_id` BIGINT UNSIGNED NOT NULL,
  `name` VARCHAR(255) NOT NULL,
  `token` VARCHAR(64) NOT NULL,
  `abilities` TEXT NULL,
  `last_used_at` TIMESTAMP NULL DEFAULT NULL,
  `expires_at` TIMESTAMP NULL DEFAULT NULL,
  `created_at` TIMESTAMP NULL DEFAULT NULL,
  `updated_at` TIMESTAMP NULL DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `personal_access_tokens_token_unique` (`token`),
  KEY `personal_access_tokens_tokenable_type_tokenable_id_index` (`tokenable_type`,`tokenable_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- =============================================================================
-- Tenancy & identity
-- =============================================================================

CREATE TABLE `schools` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `name` VARCHAR(255) NOT NULL,
  `code` VARCHAR(255) NOT NULL,
  `address` VARCHAR(255) NOT NULL,
  `phone` VARCHAR(255) NOT NULL,
  `email` VARCHAR(255) NOT NULL,
  `website` VARCHAR(255) NULL DEFAULT NULL,
  `logo` VARCHAR(255) NULL DEFAULT NULL,
  `is_active` TINYINT(1) NOT NULL DEFAULT 1,
  `created_at` TIMESTAMP NULL DEFAULT NULL,
  `updated_at` TIMESTAMP NULL DEFAULT NULL,
  `deleted_at` TIMESTAMP NULL DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `schools_code_unique` (`code`),
  UNIQUE KEY `schools_email_unique` (`email`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `school_admins` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `user_id` BIGINT UNSIGNED NOT NULL,
  `school_id` BIGINT UNSIGNED NOT NULL,
  `phone` VARCHAR(255) NOT NULL,
  `profile_photo` VARCHAR(255) NULL DEFAULT NULL,
  `permissions` JSON NULL,
  `created_at` TIMESTAMP NULL DEFAULT NULL,
  `updated_at` TIMESTAMP NULL DEFAULT NULL,
  `deleted_at` TIMESTAMP NULL DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `school_admins_user_id_foreign` (`user_id`),
  KEY `school_admins_school_id_foreign` (`school_id`),
  CONSTRAINT `school_admins_user_id_foreign` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`) ON DELETE CASCADE,
  CONSTRAINT `school_admins_school_id_foreign` FOREIGN KEY (`school_id`) REFERENCES `schools` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `super_admins` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `user_id` BIGINT UNSIGNED NOT NULL,
  `phone` VARCHAR(255) NULL DEFAULT NULL,
  `profile_photo` VARCHAR(255) NULL DEFAULT NULL,
  `permissions` JSON NULL,
  `created_at` TIMESTAMP NULL DEFAULT NULL,
  `updated_at` TIMESTAMP NULL DEFAULT NULL,
  `deleted_at` TIMESTAMP NULL DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `super_admins_user_id_foreign` (`user_id`),
  CONSTRAINT `super_admins_user_id_foreign` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `teachers` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `user_id` BIGINT UNSIGNED NOT NULL,
  `school_id` BIGINT UNSIGNED NOT NULL,
  `employee_id` VARCHAR(255) NOT NULL,
  `phone` VARCHAR(255) NOT NULL,
  `date_of_birth` DATE NOT NULL,
  `joining_date` DATE NOT NULL,
  `gender` ENUM('male','female','other') NOT NULL,
  `qualification` VARCHAR(255) NOT NULL,
  `profile_photo` VARCHAR(255) NULL DEFAULT NULL,
  `address` TEXT NOT NULL,
  `specializations` JSON NULL,
  `created_at` TIMESTAMP NULL DEFAULT NULL,
  `updated_at` TIMESTAMP NULL DEFAULT NULL,
  `deleted_at` TIMESTAMP NULL DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `teachers_employee_id_unique` (`employee_id`),
  KEY `teachers_user_id_foreign` (`user_id`),
  KEY `teachers_school_id_foreign` (`school_id`),
  CONSTRAINT `teachers_user_id_foreign` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`) ON DELETE CASCADE,
  CONSTRAINT `teachers_school_id_foreign` FOREIGN KEY (`school_id`) REFERENCES `schools` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `parents` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `user_id` BIGINT UNSIGNED NOT NULL,
  `phone` VARCHAR(255) NOT NULL,
  `alternate_phone` VARCHAR(255) NULL DEFAULT NULL,
  `gender` ENUM('male','female','other') NOT NULL,
  `occupation` VARCHAR(255) NULL DEFAULT NULL,
  `profile_photo` VARCHAR(255) NULL DEFAULT NULL,
  `address` TEXT NOT NULL,
  `relationship` VARCHAR(255) NOT NULL,
  `created_at` TIMESTAMP NULL DEFAULT NULL,
  `updated_at` TIMESTAMP NULL DEFAULT NULL,
  `deleted_at` TIMESTAMP NULL DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `parents_user_id_foreign` (`user_id`),
  CONSTRAINT `parents_user_id_foreign` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- NOTE: students have NO user_id — they cannot authenticate (see A13).
-- `roll_number` was dropped by 2025_08_20_175619; it lives on class_student.
CREATE TABLE `students` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `school_id` BIGINT UNSIGNED NOT NULL,
  `created_by` BIGINT UNSIGNED NULL DEFAULT NULL,
  `admission_number` VARCHAR(255) NOT NULL,
  `first_name` VARCHAR(255) NOT NULL,
  `last_name` VARCHAR(255) NOT NULL,
  `date_of_birth` DATE NOT NULL,
  `gender` ENUM('male','female','other') NOT NULL,
  `admission_date` DATE NOT NULL,
  `blood_group` VARCHAR(255) NULL DEFAULT NULL,
  `profile_photo` VARCHAR(255) NULL DEFAULT NULL,
  `address` TEXT NOT NULL,
  `phone` VARCHAR(255) NULL DEFAULT NULL,
  `is_active` TINYINT(1) NOT NULL DEFAULT 1,
  `created_at` TIMESTAMP NULL DEFAULT NULL,
  `updated_at` TIMESTAMP NULL DEFAULT NULL,
  `deleted_at` TIMESTAMP NULL DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `students_admission_number_unique` (`admission_number`),
  KEY `students_school_id_foreign` (`school_id`),
  KEY `students_created_by_foreign` (`created_by`),
  KEY `idx_students_school_active` (`school_id`,`is_active`),
  CONSTRAINT `students_school_id_foreign` FOREIGN KEY (`school_id`) REFERENCES `schools` (`id`) ON DELETE CASCADE,
  CONSTRAINT `students_created_by_foreign` FOREIGN KEY (`created_by`) REFERENCES `users` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `parent_student` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `parent_id` BIGINT UNSIGNED NOT NULL,
  `student_id` BIGINT UNSIGNED NOT NULL,
  `relationship` VARCHAR(255) NOT NULL,
  `is_primary` TINYINT(1) NOT NULL DEFAULT 0,
  `created_at` TIMESTAMP NULL DEFAULT NULL,
  `updated_at` TIMESTAMP NULL DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `parent_student_parent_id_foreign` (`parent_id`),
  KEY `parent_student_student_id_foreign` (`student_id`),
  CONSTRAINT `parent_student_parent_id_foreign` FOREIGN KEY (`parent_id`) REFERENCES `parents` (`id`) ON DELETE CASCADE,
  CONSTRAINT `parent_student_student_id_foreign` FOREIGN KEY (`student_id`) REFERENCES `students` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- =============================================================================
-- Academics
-- =============================================================================

CREATE TABLE `academic_years` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `school_id` BIGINT UNSIGNED NOT NULL,
  `year_label` VARCHAR(20) NOT NULL,
  `display_name` VARCHAR(255) NOT NULL,
  `start_date` DATE NOT NULL,
  `end_date` DATE NOT NULL,
  `is_current` TINYINT(1) NOT NULL DEFAULT 0,
  `status` ENUM('upcoming','active','promotion_period','completed') NOT NULL DEFAULT 'upcoming',
  `promotion_start_date` DATE NULL DEFAULT NULL,
  `promotion_end_date` DATE NULL DEFAULT NULL,
  `settings` JSON NULL,
  `created_at` TIMESTAMP NULL DEFAULT NULL,
  `updated_at` TIMESTAMP NULL DEFAULT NULL,
  `deleted_at` TIMESTAMP NULL DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `academic_years_school_id_year_label_unique` (`school_id`,`year_label`),
  KEY `academic_years_school_id_is_current_index` (`school_id`,`is_current`),
  KEY `academic_years_school_id_status_index` (`school_id`,`status`),
  CONSTRAINT `academic_years_school_id_foreign` FOREIGN KEY (`school_id`) REFERENCES `schools` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `classes` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `school_id` BIGINT UNSIGNED NOT NULL,
  `name` VARCHAR(255) NOT NULL,
  `section` VARCHAR(255) NULL DEFAULT NULL,
  `grade_level` INT NOT NULL,
  `capacity` INT NOT NULL DEFAULT 30,
  `class_teacher_id` BIGINT UNSIGNED NULL DEFAULT NULL,
  `description` TEXT NULL,
  `is_active` TINYINT(1) NOT NULL DEFAULT 1,
  `promotes_to_class_id` BIGINT UNSIGNED NULL DEFAULT NULL,
  `created_at` TIMESTAMP NULL DEFAULT NULL,
  `updated_at` TIMESTAMP NULL DEFAULT NULL,
  `deleted_at` TIMESTAMP NULL DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `classes_school_id_name_section_unique` (`school_id`,`name`,`section`),
  KEY `classes_class_teacher_id_foreign` (`class_teacher_id`),
  KEY `classes_promotes_to_class_id_foreign` (`promotes_to_class_id`),
  KEY `idx_classes_school_active` (`school_id`,`is_active`),
  CONSTRAINT `classes_school_id_foreign` FOREIGN KEY (`school_id`) REFERENCES `schools` (`id`) ON DELETE CASCADE,
  CONSTRAINT `classes_class_teacher_id_foreign` FOREIGN KEY (`class_teacher_id`) REFERENCES `teachers` (`id`),
  CONSTRAINT `classes_promotes_to_class_id_foreign` FOREIGN KEY (`promotes_to_class_id`) REFERENCES `classes` (`id`) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `subjects` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `school_id` BIGINT UNSIGNED NOT NULL,
  `name` VARCHAR(255) NOT NULL,
  `code` VARCHAR(255) NOT NULL,
  `description` TEXT NULL,
  `is_active` TINYINT(1) NOT NULL DEFAULT 1,
  `created_at` TIMESTAMP NULL DEFAULT NULL,
  `updated_at` TIMESTAMP NULL DEFAULT NULL,
  `deleted_at` TIMESTAMP NULL DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `subjects_code_unique` (`code`),
  KEY `subjects_school_id_foreign` (`school_id`),
  CONSTRAINT `subjects_school_id_foreign` FOREIGN KEY (`school_id`) REFERENCES `schools` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `class_student` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `class_id` BIGINT UNSIGNED NOT NULL,
  `academic_year_id` BIGINT UNSIGNED NULL DEFAULT NULL,
  `student_id` BIGINT UNSIGNED NOT NULL,
  `roll_number` INT NOT NULL,
  `enrolled_date` DATE NOT NULL,
  `left_date` DATE NULL DEFAULT NULL,
  `is_active` TINYINT(1) NOT NULL DEFAULT 1,
  `enrollment_type` ENUM('promoted','transferred','new_admission','repeated') NOT NULL DEFAULT 'new_admission',
  `enrollment_notes` TEXT NULL,
  `created_at` TIMESTAMP NULL DEFAULT NULL,
  `updated_at` TIMESTAMP NULL DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `class_student_class_id_roll_number_unique` (`class_id`,`roll_number`),
  UNIQUE KEY `class_student_class_id_student_id_unique` (`class_id`,`student_id`),
  KEY `class_student_student_id_foreign` (`student_id`),
  KEY `class_student_academic_year_id_is_active_index` (`academic_year_id`,`is_active`),
  KEY `idx_class_student_active` (`class_id`,`student_id`,`is_active`),
  CONSTRAINT `class_student_class_id_foreign` FOREIGN KEY (`class_id`) REFERENCES `classes` (`id`) ON DELETE CASCADE,
  CONSTRAINT `class_student_student_id_foreign` FOREIGN KEY (`student_id`) REFERENCES `students` (`id`) ON DELETE CASCADE,
  CONSTRAINT `class_student_academic_year_id_foreign` FOREIGN KEY (`academic_year_id`) REFERENCES `academic_years` (`id`) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `class_subject` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `class_id` BIGINT UNSIGNED NOT NULL,
  `subject_id` BIGINT UNSIGNED NOT NULL,
  `created_at` TIMESTAMP NULL DEFAULT NULL,
  `updated_at` TIMESTAMP NULL DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `class_subject_class_id_subject_id_unique` (`class_id`,`subject_id`),
  KEY `class_subject_subject_id_foreign` (`subject_id`),
  CONSTRAINT `class_subject_class_id_foreign` FOREIGN KEY (`class_id`) REFERENCES `classes` (`id`) ON DELETE CASCADE,
  CONSTRAINT `class_subject_subject_id_foreign` FOREIGN KEY (`subject_id`) REFERENCES `subjects` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `class_schedules` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `school_id` BIGINT UNSIGNED NOT NULL,
  `academic_year_id` BIGINT UNSIGNED NULL DEFAULT NULL,
  `class_id` BIGINT UNSIGNED NOT NULL,
  `subject_id` BIGINT UNSIGNED NOT NULL,
  `teacher_id` BIGINT UNSIGNED NOT NULL,
  `day_of_week` ENUM('monday','tuesday','wednesday','thursday','friday','saturday','sunday') NOT NULL,
  `start_time` TIME NOT NULL,
  `end_time` TIME NOT NULL,
  `room_number` VARCHAR(255) NULL DEFAULT NULL,
  `notes` TEXT NULL,
  `is_active` TINYINT(1) NOT NULL DEFAULT 1,
  `created_at` TIMESTAMP NULL DEFAULT NULL,
  `updated_at` TIMESTAMP NULL DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `class_schedule_unique` (`class_id`,`day_of_week`,`start_time`),
  KEY `teacher_schedule_index` (`teacher_id`,`day_of_week`,`start_time`),
  KEY `class_schedules_school_id_foreign` (`school_id`),
  KEY `class_schedules_subject_id_foreign` (`subject_id`),
  KEY `class_schedules_school_id_academic_year_id_class_id_index` (`school_id`,`academic_year_id`,`class_id`),
  CONSTRAINT `class_schedules_school_id_foreign` FOREIGN KEY (`school_id`) REFERENCES `schools` (`id`) ON DELETE CASCADE,
  CONSTRAINT `class_schedules_class_id_foreign` FOREIGN KEY (`class_id`) REFERENCES `classes` (`id`) ON DELETE CASCADE,
  CONSTRAINT `class_schedules_subject_id_foreign` FOREIGN KEY (`subject_id`) REFERENCES `subjects` (`id`) ON DELETE CASCADE,
  CONSTRAINT `class_schedules_teacher_id_foreign` FOREIGN KEY (`teacher_id`) REFERENCES `teachers` (`id`) ON DELETE CASCADE,
  CONSTRAINT `class_schedules_academic_year_id_foreign` FOREIGN KEY (`academic_year_id`) REFERENCES `academic_years` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `attendances` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `school_id` BIGINT UNSIGNED NOT NULL,
  `academic_year_id` BIGINT UNSIGNED NULL DEFAULT NULL,
  `class_id` BIGINT UNSIGNED NOT NULL,
  `student_id` BIGINT UNSIGNED NOT NULL,
  `date` DATE NOT NULL,
  `status` ENUM('present','absent','late','excused','leave') NOT NULL,
  `check_in_time` TIME NULL DEFAULT NULL,
  `check_out_time` TIME NULL DEFAULT NULL,
  `remarks` TEXT NULL,
  `marked_by` BIGINT UNSIGNED NOT NULL,
  `created_at` TIMESTAMP NULL DEFAULT NULL,
  `updated_at` TIMESTAMP NULL DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `attendances_student_id_date_unique` (`student_id`,`date`),
  KEY `attendances_school_id_class_id_date_index` (`school_id`,`class_id`,`date`),
  KEY `attendances_marked_by_foreign` (`marked_by`),
  KEY `attendances_school_id_academic_year_id_student_id_date_index` (`school_id`,`academic_year_id`,`student_id`,`date`),
  KEY `attendances_academic_year_id_class_id_date_index` (`academic_year_id`,`class_id`,`date`),
  KEY `idx_attendances_school_date` (`school_id`,`date`),
  KEY `idx_attendances_date_status` (`date`,`status`),
  CONSTRAINT `attendances_school_id_foreign` FOREIGN KEY (`school_id`) REFERENCES `schools` (`id`) ON DELETE CASCADE,
  CONSTRAINT `attendances_class_id_foreign` FOREIGN KEY (`class_id`) REFERENCES `classes` (`id`) ON DELETE CASCADE,
  CONSTRAINT `attendances_student_id_foreign` FOREIGN KEY (`student_id`) REFERENCES `students` (`id`) ON DELETE CASCADE,
  CONSTRAINT `attendances_marked_by_foreign` FOREIGN KEY (`marked_by`) REFERENCES `users` (`id`),
  CONSTRAINT `attendances_academic_year_id_foreign` FOREIGN KEY (`academic_year_id`) REFERENCES `academic_years` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- =============================================================================
-- Platform: modules & settings
-- =============================================================================

CREATE TABLE `modules` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `name` VARCHAR(255) NOT NULL,
  `slug` VARCHAR(255) NOT NULL,
  `description` TEXT NOT NULL,
  `monthly_price` DECIMAL(8,2) NOT NULL DEFAULT 0.00,
  `yearly_price` DECIMAL(8,2) NOT NULL DEFAULT 0.00,
  `features` JSON NULL,
  `is_active` TINYINT(1) NOT NULL DEFAULT 1,
  `sort_order` INT NOT NULL DEFAULT 0,
  `created_at` TIMESTAMP NULL DEFAULT NULL,
  `updated_at` TIMESTAMP NULL DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `modules_slug_unique` (`slug`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `school_modules` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `school_id` BIGINT UNSIGNED NOT NULL,
  `module_id` BIGINT UNSIGNED NOT NULL,
  `activated_at` DATE NOT NULL,
  `expires_at` DATE NULL DEFAULT NULL,
  `status` ENUM('active','inactive','expired','trial') NOT NULL DEFAULT 'trial',
  `settings` JSON NULL,
  `created_at` TIMESTAMP NULL DEFAULT NULL,
  `updated_at` TIMESTAMP NULL DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `school_modules_school_id_module_id_unique` (`school_id`,`module_id`),
  KEY `school_modules_module_id_foreign` (`module_id`),
  CONSTRAINT `school_modules_school_id_foreign` FOREIGN KEY (`school_id`) REFERENCES `schools` (`id`) ON DELETE CASCADE,
  CONSTRAINT `school_modules_module_id_foreign` FOREIGN KEY (`module_id`) REFERENCES `modules` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `school_settings` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `school_id` BIGINT UNSIGNED NOT NULL,
  `key` VARCHAR(255) NOT NULL,
  `value` TEXT NULL,
  `type` VARCHAR(255) NOT NULL DEFAULT 'string',
  `category` VARCHAR(255) NOT NULL DEFAULT 'general',
  `description` VARCHAR(255) NULL DEFAULT NULL,
  `is_active` TINYINT(1) NOT NULL DEFAULT 1,
  `created_at` TIMESTAMP NULL DEFAULT NULL,
  `updated_at` TIMESTAMP NULL DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `school_settings_school_id_key_unique` (`school_id`,`key`),
  KEY `school_settings_school_id_key_index` (`school_id`,`key`),
  KEY `school_settings_school_id_category_index` (`school_id`,`category`),
  CONSTRAINT `school_settings_school_id_foreign` FOREIGN KEY (`school_id`) REFERENCES `schools` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- Self-referencing menu tree with a STRING primary key.
CREATE TABLE `admin_menus` (
  `id` VARCHAR(255) NOT NULL,
  `name` VARCHAR(255) NOT NULL,
  `code` VARCHAR(255) NOT NULL,
  `parent_id` VARCHAR(255) NULL DEFAULT NULL,
  `type` ENUM('GROUP','MENU','CATALOGUE') NOT NULL,
  `icon` VARCHAR(255) NULL DEFAULT NULL,
  `path` VARCHAR(255) NULL DEFAULT NULL,
  `component` VARCHAR(255) NULL DEFAULT NULL,
  `meta` JSON NULL,
  `sort_order` INT NOT NULL DEFAULT 0,
  `is_active` TINYINT(1) NOT NULL DEFAULT 1,
  `created_at` TIMESTAMP NULL DEFAULT NULL,
  `updated_at` TIMESTAMP NULL DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `admin_menus_parent_id_type_sort_order_index` (`parent_id`,`type`,`sort_order`),
  KEY `admin_menus_code_index` (`code`),
  KEY `admin_menus_is_active_index` (`is_active`),
  CONSTRAINT `admin_menus_parent_id_foreign` FOREIGN KEY (`parent_id`) REFERENCES `admin_menus` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `activity_logs` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `school_id` BIGINT UNSIGNED NULL DEFAULT NULL,
  `user_id` BIGINT UNSIGNED NULL DEFAULT NULL,
  `user_type` VARCHAR(255) NULL DEFAULT NULL,
  `user_name` VARCHAR(255) NULL DEFAULT NULL,
  `action` VARCHAR(255) NOT NULL,
  `module` VARCHAR(255) NOT NULL,
  `description` VARCHAR(255) NOT NULL,
  `subject_type` VARCHAR(255) NULL DEFAULT NULL,
  `subject_id` BIGINT UNSIGNED NULL DEFAULT NULL,
  `properties` JSON NULL,
  `ip_address` VARCHAR(45) NULL DEFAULT NULL,
  `user_agent` TEXT NULL,
  `severity` ENUM('info','warning','error','critical') NOT NULL DEFAULT 'info',
  `response_time_ms` INT UNSIGNED NULL DEFAULT NULL,
  `created_at` TIMESTAMP NULL DEFAULT NULL,
  `updated_at` TIMESTAMP NULL DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `activity_logs_school_id_created_at_index` (`school_id`,`created_at`),
  KEY `activity_logs_user_id_created_at_index` (`user_id`,`created_at`),
  KEY `activity_logs_action_module_index` (`action`,`module`),
  KEY `activity_logs_subject_type_subject_id_index` (`subject_type`,`subject_id`),
  KEY `activity_logs_created_at_index` (`created_at`),
  CONSTRAINT `activity_logs_school_id_foreign` FOREIGN KEY (`school_id`) REFERENCES `schools` (`id`) ON DELETE CASCADE,
  CONSTRAINT `activity_logs_user_id_foreign` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- =============================================================================
-- Events & acknowledgments
-- =============================================================================

CREATE TABLE `events` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `school_id` BIGINT UNSIGNED NOT NULL,
  `created_by` BIGINT UNSIGNED NOT NULL,
  `title` VARCHAR(255) NOT NULL,
  `description` TEXT NULL,
  `type` ENUM('announcement','holiday','exam','meeting','sports','cultural','academic','emergency','other') NOT NULL,
  `priority` ENUM('low','medium','high','urgent') NOT NULL DEFAULT 'medium',
  `event_date` DATE NOT NULL,
  `start_time` TIME NULL DEFAULT NULL,
  `end_time` TIME NULL DEFAULT NULL,
  `location` VARCHAR(255) NULL DEFAULT NULL,
  `target_audience` JSON NULL,
  `affected_classes` JSON NULL,
  `is_recurring` TINYINT(1) NOT NULL DEFAULT 0,
  `recurrence_type` ENUM('daily','weekly','monthly','yearly') NULL DEFAULT NULL,
  `recurrence_end_date` DATE NULL DEFAULT NULL,
  `requires_acknowledgment` TINYINT(1) NOT NULL DEFAULT 0,
  `is_published` TINYINT(1) NOT NULL DEFAULT 1,
  `published_at` TIMESTAMP NULL DEFAULT NULL,
  `attachments` JSON NULL,
  `created_at` TIMESTAMP NULL DEFAULT NULL,
  `updated_at` TIMESTAMP NULL DEFAULT NULL,
  `deleted_at` TIMESTAMP NULL DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `events_school_id_event_date_index` (`school_id`,`event_date`),
  KEY `events_school_id_type_index` (`school_id`,`type`),
  KEY `events_event_date_is_published_index` (`event_date`,`is_published`),
  KEY `events_created_by_foreign` (`created_by`),
  CONSTRAINT `events_school_id_foreign` FOREIGN KEY (`school_id`) REFERENCES `schools` (`id`) ON DELETE CASCADE,
  CONSTRAINT `events_created_by_foreign` FOREIGN KEY (`created_by`) REFERENCES `users` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `event_acknowledgments` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `event_id` BIGINT UNSIGNED NOT NULL,
  `user_id` BIGINT UNSIGNED NOT NULL,
  `acknowledged_at` TIMESTAMP NOT NULL,
  `comments` TEXT NULL,
  `created_at` TIMESTAMP NULL DEFAULT NULL,
  `updated_at` TIMESTAMP NULL DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `event_acknowledgments_event_id_user_id_unique` (`event_id`,`user_id`),
  KEY `event_acknowledgments_user_id_foreign` (`user_id`),
  CONSTRAINT `event_acknowledgments_event_id_foreign` FOREIGN KEY (`event_id`) REFERENCES `events` (`id`) ON DELETE CASCADE,
  CONSTRAINT `event_acknowledgments_user_id_foreign` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- =============================================================================
-- Assignments
-- =============================================================================

CREATE TABLE `assignments` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `school_id` BIGINT UNSIGNED NOT NULL,
  `academic_year_id` BIGINT UNSIGNED NULL DEFAULT NULL,
  `teacher_id` BIGINT UNSIGNED NOT NULL,
  `class_id` BIGINT UNSIGNED NOT NULL,
  `subject_id` BIGINT UNSIGNED NOT NULL,
  `title` VARCHAR(255) NOT NULL,
  `description` TEXT NULL,
  `instructions` TEXT NULL,
  `type` ENUM('homework','project','quiz','classwork','assessment') NOT NULL DEFAULT 'homework',
  `status` ENUM('draft','published','completed','graded') NOT NULL DEFAULT 'draft',
  `assigned_date` DATE NOT NULL,
  `due_date` DATE NOT NULL,
  `due_time` TIME NULL DEFAULT NULL,
  `max_marks` INT NOT NULL DEFAULT 100,
  `attachments` JSON NULL,
  `allow_late_submission` TINYINT(1) NOT NULL DEFAULT 0,
  `grading_criteria` TEXT NULL,
  `is_active` TINYINT(1) NOT NULL DEFAULT 1,
  `created_at` TIMESTAMP NULL DEFAULT NULL,
  `updated_at` TIMESTAMP NULL DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `assignments_school_id_class_id_subject_id_index` (`school_id`,`class_id`,`subject_id`),
  KEY `assignments_teacher_id_status_index` (`teacher_id`,`status`),
  KEY `assignments_due_date_status_index` (`due_date`,`status`),
  KEY `assignments_subject_id_foreign` (`subject_id`),
  KEY `assignments_school_id_academic_year_id_class_id_index` (`school_id`,`academic_year_id`,`class_id`),
  KEY `idx_assignments_school_teacher` (`school_id`,`teacher_id`),
  KEY `idx_assignments_created_status` (`created_at`,`status`),
  CONSTRAINT `assignments_school_id_foreign` FOREIGN KEY (`school_id`) REFERENCES `schools` (`id`) ON DELETE CASCADE,
  CONSTRAINT `assignments_teacher_id_foreign` FOREIGN KEY (`teacher_id`) REFERENCES `teachers` (`id`) ON DELETE CASCADE,
  CONSTRAINT `assignments_class_id_foreign` FOREIGN KEY (`class_id`) REFERENCES `classes` (`id`) ON DELETE CASCADE,
  CONSTRAINT `assignments_subject_id_foreign` FOREIGN KEY (`subject_id`) REFERENCES `subjects` (`id`) ON DELETE CASCADE,
  CONSTRAINT `assignments_academic_year_id_foreign` FOREIGN KEY (`academic_year_id`) REFERENCES `academic_years` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `assignment_submissions` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `assignment_id` BIGINT UNSIGNED NOT NULL,
  `student_id` BIGINT UNSIGNED NOT NULL,
  `content` TEXT NULL,
  `attachments` JSON NULL,
  `status` ENUM('pending','submitted','graded','returned') NOT NULL DEFAULT 'pending',
  `submitted_at` DATETIME NULL DEFAULT NULL,
  `marks_obtained` DECIMAL(5,2) NULL DEFAULT NULL,
  `teacher_feedback` TEXT NULL,
  `grading_details` JSON NULL,
  `graded_at` DATETIME NULL DEFAULT NULL,
  `graded_by` BIGINT UNSIGNED NULL DEFAULT NULL,
  `is_late_submission` TINYINT(1) NOT NULL DEFAULT 0,
  `created_at` TIMESTAMP NULL DEFAULT NULL,
  `updated_at` TIMESTAMP NULL DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `assignment_submissions_assignment_id_student_id_unique` (`assignment_id`,`student_id`),
  KEY `assignment_submissions_assignment_id_status_index` (`assignment_id`,`status`),
  KEY `assignment_submissions_student_id_status_index` (`student_id`,`status`),
  KEY `assignment_submissions_submitted_at_index` (`submitted_at`),
  KEY `assignment_submissions_graded_by_foreign` (`graded_by`),
  KEY `idx_assignment_submissions_assignment_status` (`assignment_id`,`status`),
  KEY `idx_assignment_submissions_assignment_id` (`assignment_id`),
  KEY `idx_assignment_submissions_status` (`status`),
  CONSTRAINT `assignment_submissions_assignment_id_foreign` FOREIGN KEY (`assignment_id`) REFERENCES `assignments` (`id`) ON DELETE CASCADE,
  CONSTRAINT `assignment_submissions_student_id_foreign` FOREIGN KEY (`student_id`) REFERENCES `students` (`id`) ON DELETE CASCADE,
  CONSTRAINT `assignment_submissions_graded_by_foreign` FOREIGN KEY (`graded_by`) REFERENCES `teachers` (`id`) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- =============================================================================
-- Assessments
-- =============================================================================

CREATE TABLE `assessment_types` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `school_id` BIGINT UNSIGNED NOT NULL,
  `name` VARCHAR(255) NOT NULL,
  `display_name` VARCHAR(255) NOT NULL,
  `description` TEXT NULL,
  `frequency` VARCHAR(255) NOT NULL,
  `weightage_percentage` INT NOT NULL DEFAULT 0,
  `sort_order` INT NOT NULL DEFAULT 0,
  `is_active` TINYINT(1) NOT NULL DEFAULT 1,
  `is_gradebook_component` TINYINT(1) NOT NULL DEFAULT 1,
  `settings` JSON NULL,
  `created_at` TIMESTAMP NULL DEFAULT NULL,
  `updated_at` TIMESTAMP NULL DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `assessment_types_school_id_name_unique` (`school_id`,`name`),
  KEY `assessment_types_school_id_is_active_index` (`school_id`,`is_active`),
  CONSTRAINT `assessment_types_school_id_foreign` FOREIGN KEY (`school_id`) REFERENCES `schools` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `assessments` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `school_id` BIGINT UNSIGNED NOT NULL,
  `academic_year_id` BIGINT UNSIGNED NULL DEFAULT NULL,
  `assessment_type_id` BIGINT UNSIGNED NOT NULL,
  `class_id` BIGINT UNSIGNED NOT NULL,
  `subject_id` BIGINT UNSIGNED NOT NULL,
  `teacher_id` BIGINT UNSIGNED NOT NULL,
  `title` VARCHAR(255) NOT NULL,
  `code` VARCHAR(255) NULL DEFAULT NULL,
  `description` TEXT NULL,
  `assessment_date` DATE NOT NULL,
  `start_time` TIME NOT NULL,
  `end_time` TIME NOT NULL,
  `duration_minutes` INT NOT NULL,
  `total_marks` INT NOT NULL,
  `passing_marks` INT NOT NULL,
  `marking_scheme` JSON NULL,
  `syllabus_covered` TEXT NULL,
  `topics` JSON NULL,
  `instructions` JSON NULL,
  `status` ENUM('scheduled','in_progress','completed','results_published','cancelled') NOT NULL DEFAULT 'scheduled',
  -- Free-text academic year label, distinct from the academic_year_id FK.
  `academic_year` VARCHAR(255) NOT NULL,
  `term` VARCHAR(255) NULL DEFAULT NULL,
  `is_active` TINYINT(1) NOT NULL DEFAULT 1,
  `custom_fields` JSON NULL,
  `created_at` TIMESTAMP NULL DEFAULT NULL,
  `updated_at` TIMESTAMP NULL DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `assessments_school_id_class_id_assessment_date_index` (`school_id`,`class_id`,`assessment_date`),
  KEY `assessments_assessment_type_id_status_index` (`assessment_type_id`,`status`),
  KEY `assessments_academic_year_term_index` (`academic_year`,`term`),
  KEY `assessments_subject_id_foreign` (`subject_id`),
  KEY `assessments_teacher_id_foreign` (`teacher_id`),
  KEY `assessments_school_id_academic_year_id_class_id_index` (`school_id`,`academic_year_id`,`class_id`),
  CONSTRAINT `assessments_school_id_foreign` FOREIGN KEY (`school_id`) REFERENCES `schools` (`id`) ON DELETE CASCADE,
  CONSTRAINT `assessments_assessment_type_id_foreign` FOREIGN KEY (`assessment_type_id`) REFERENCES `assessment_types` (`id`) ON DELETE CASCADE,
  CONSTRAINT `assessments_class_id_foreign` FOREIGN KEY (`class_id`) REFERENCES `classes` (`id`) ON DELETE CASCADE,
  CONSTRAINT `assessments_subject_id_foreign` FOREIGN KEY (`subject_id`) REFERENCES `subjects` (`id`) ON DELETE CASCADE,
  CONSTRAINT `assessments_teacher_id_foreign` FOREIGN KEY (`teacher_id`) REFERENCES `teachers` (`id`) ON DELETE CASCADE,
  CONSTRAINT `assessments_academic_year_id_foreign` FOREIGN KEY (`academic_year_id`) REFERENCES `academic_years` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `assessment_results` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `assessment_id` BIGINT UNSIGNED NOT NULL,
  `student_id` BIGINT UNSIGNED NOT NULL,
  `marks_obtained` DECIMAL(8,2) NOT NULL,
  `percentage` DECIMAL(5,2) NOT NULL,
  `grade` VARCHAR(255) NULL DEFAULT NULL,
  `result_status` ENUM('pass','fail','absent','exempted') NOT NULL DEFAULT 'pass',
  `remarks` TEXT NULL,
  `section_wise_marks` JSON NULL,
  `is_absent` TINYINT(1) NOT NULL DEFAULT 0,
  `absence_reason` TEXT NULL,
  `result_published_at` TIMESTAMP NULL DEFAULT NULL,
  `published_by` BIGINT UNSIGNED NULL DEFAULT NULL,
  `entered_by` BIGINT UNSIGNED NOT NULL,
  `created_at` TIMESTAMP NULL DEFAULT NULL,
  `updated_at` TIMESTAMP NULL DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `assessment_results_assessment_id_student_id_unique` (`assessment_id`,`student_id`),
  KEY `assessment_results_student_id_result_status_index` (`student_id`,`result_status`),
  KEY `assessment_results_assessment_id_percentage_index` (`assessment_id`,`percentage`),
  KEY `assessment_results_published_by_foreign` (`published_by`),
  KEY `assessment_results_entered_by_foreign` (`entered_by`),
  KEY `idx_assessment_results_student_published` (`student_id`,`result_published_at`),
  KEY `idx_assessment_results_assessment_published` (`assessment_id`,`result_published_at`),
  CONSTRAINT `assessment_results_assessment_id_foreign` FOREIGN KEY (`assessment_id`) REFERENCES `assessments` (`id`) ON DELETE CASCADE,
  CONSTRAINT `assessment_results_student_id_foreign` FOREIGN KEY (`student_id`) REFERENCES `students` (`id`) ON DELETE CASCADE,
  CONSTRAINT `assessment_results_published_by_foreign` FOREIGN KEY (`published_by`) REFERENCES `users` (`id`),
  CONSTRAINT `assessment_results_entered_by_foreign` FOREIGN KEY (`entered_by`) REFERENCES `users` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- Legacy, superseded by assessment_results (A5). Retained so existing rows
-- remain readable; no endpoints are exposed for it.
CREATE TABLE `unit_test_results` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `unit_test_id` BIGINT UNSIGNED NOT NULL,
  `student_id` BIGINT UNSIGNED NOT NULL,
  `marks_obtained` INT NOT NULL,
  `percentage` DECIMAL(5,2) NOT NULL,
  `grade` VARCHAR(255) NOT NULL,
  `result_status` ENUM('pass','fail','absent','exempted') NOT NULL DEFAULT 'pass',
  `is_absent` TINYINT(1) NOT NULL DEFAULT 0,
  `remarks` TEXT NULL,
  `subject_wise_marks` JSON NULL,
  `rank_in_class` INT NULL DEFAULT NULL,
  `class_average` DECIMAL(5,2) NULL DEFAULT NULL,
  `is_improvement_needed` TINYINT(1) NOT NULL DEFAULT 0,
  `created_at` TIMESTAMP NULL DEFAULT NULL,
  `updated_at` TIMESTAMP NULL DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `unit_test_results_unit_test_id_student_id_unique` (`unit_test_id`,`student_id`),
  KEY `unit_test_results_student_id_percentage_index` (`student_id`,`percentage`),
  KEY `unit_test_results_unit_test_id_marks_obtained_index` (`unit_test_id`,`marks_obtained`),
  CONSTRAINT `unit_test_results_unit_test_id_foreign` FOREIGN KEY (`unit_test_id`) REFERENCES `assessments` (`id`) ON DELETE CASCADE,
  CONSTRAINT `unit_test_results_student_id_foreign` FOREIGN KEY (`student_id`) REFERENCES `students` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- =============================================================================
-- Promotion engine
-- =============================================================================

CREATE TABLE `promotion_criteria` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `school_id` BIGINT UNSIGNED NOT NULL,
  `from_class_id` BIGINT UNSIGNED NOT NULL,
  `to_class_id` BIGINT UNSIGNED NULL DEFAULT NULL,
  `academic_year_id` BIGINT UNSIGNED NOT NULL,
  `minimum_attendance_percentage` DECIMAL(5,2) NOT NULL DEFAULT 75.00,
  `minimum_assignment_average` DECIMAL(5,2) NOT NULL DEFAULT 50.00,
  `minimum_assessment_average` DECIMAL(5,2) NOT NULL DEFAULT 50.00,
  `minimum_overall_percentage` DECIMAL(5,2) NOT NULL DEFAULT 50.00,
  `promotion_weightages` JSON NULL,
  `minimum_attendance_days` INT NULL DEFAULT NULL,
  `maximum_disciplinary_actions` INT NOT NULL DEFAULT 5,
  `require_parent_meeting` TINYINT(1) NOT NULL DEFAULT 0,
  `grace_marks_allowed` DECIMAL(5,2) NOT NULL DEFAULT 5.00,
  `allow_conditional_promotion` TINYINT(1) NOT NULL DEFAULT 1,
  `has_remedial_option` TINYINT(1) NOT NULL DEFAULT 1,
  `remedial_subjects` JSON NULL,
  `is_active` TINYINT(1) NOT NULL DEFAULT 1,
  `created_at` TIMESTAMP NULL DEFAULT NULL,
  `updated_at` TIMESTAMP NULL DEFAULT NULL,
  `deleted_at` TIMESTAMP NULL DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `unique_promotion_criteria` (`school_id`,`from_class_id`,`academic_year_id`),
  KEY `promotion_criteria_school_id_academic_year_id_index` (`school_id`,`academic_year_id`),
  KEY `promotion_criteria_from_class_id_academic_year_id_index` (`from_class_id`,`academic_year_id`),
  KEY `promotion_criteria_to_class_id_foreign` (`to_class_id`),
  CONSTRAINT `promotion_criteria_school_id_foreign` FOREIGN KEY (`school_id`) REFERENCES `schools` (`id`) ON DELETE CASCADE,
  CONSTRAINT `promotion_criteria_from_class_id_foreign` FOREIGN KEY (`from_class_id`) REFERENCES `classes` (`id`) ON DELETE CASCADE,
  CONSTRAINT `promotion_criteria_to_class_id_foreign` FOREIGN KEY (`to_class_id`) REFERENCES `classes` (`id`) ON DELETE SET NULL,
  CONSTRAINT `promotion_criteria_academic_year_id_foreign` FOREIGN KEY (`academic_year_id`) REFERENCES `academic_years` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `student_promotions` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `school_id` BIGINT UNSIGNED NOT NULL,
  `student_id` BIGINT UNSIGNED NOT NULL,
  `academic_year_id` BIGINT UNSIGNED NOT NULL,
  `from_class_id` BIGINT UNSIGNED NOT NULL,
  `to_class_id` BIGINT UNSIGNED NULL DEFAULT NULL,
  `promotion_status` ENUM('pending','promoted','conditionally_promoted','failed','transferred','graduated','withdrawn') NOT NULL DEFAULT 'pending',
  `attendance_percentage` DECIMAL(5,2) NULL DEFAULT NULL,
  `assignment_average` DECIMAL(5,2) NULL DEFAULT NULL,
  `assessment_average` DECIMAL(5,2) NULL DEFAULT NULL,
  `overall_score` DECIMAL(5,2) NULL DEFAULT NULL,
  `final_percentage` DECIMAL(5,2) NULL DEFAULT NULL,
  `criteria_details` JSON NULL,
  `attendance_criteria_met` TINYINT(1) NOT NULL DEFAULT 0,
  `assignment_criteria_met` TINYINT(1) NOT NULL DEFAULT 0,
  `assessment_criteria_met` TINYINT(1) NOT NULL DEFAULT 0,
  `overall_criteria_met` TINYINT(1) NOT NULL DEFAULT 0,
  `promotion_reason` TEXT NULL,
  `admin_comments` TEXT NULL,
  `is_manual_override` TINYINT(1) NOT NULL DEFAULT 0,
  `override_reason` TEXT NULL,
  `evaluated_by` BIGINT UNSIGNED NULL DEFAULT NULL,
  `approved_by` BIGINT UNSIGNED NULL DEFAULT NULL,
  `evaluation_date` TIMESTAMP NULL DEFAULT NULL,
  `approval_date` TIMESTAMP NULL DEFAULT NULL,
  `requires_remedial` TINYINT(1) NOT NULL DEFAULT 0,
  `remedial_subjects` JSON NULL,
  `remedial_deadline` DATE NULL DEFAULT NULL,
  `remedial_status` ENUM('not_required','pending','in_progress','completed','failed') NOT NULL DEFAULT 'not_required',
  `parent_notified` TINYINT(1) NOT NULL DEFAULT 0,
  `parent_notification_date` TIMESTAMP NULL DEFAULT NULL,
  `parent_meeting_required` TINYINT(1) NOT NULL DEFAULT 0,
  `parent_meeting_completed` TINYINT(1) NOT NULL DEFAULT 0,
  `parent_meeting_date` TIMESTAMP NULL DEFAULT NULL,
  `created_at` TIMESTAMP NULL DEFAULT NULL,
  `updated_at` TIMESTAMP NULL DEFAULT NULL,
  `deleted_at` TIMESTAMP NULL DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `student_promotions_student_id_academic_year_id_unique` (`student_id`,`academic_year_id`),
  KEY `student_promotions_school_id_academic_year_id_index` (`school_id`,`academic_year_id`),
  KEY `student_promotions_student_id_academic_year_id_index` (`student_id`,`academic_year_id`),
  KEY `student_promotions_promotion_status_index` (`promotion_status`),
  KEY `student_promotions_from_class_id_academic_year_id_index` (`from_class_id`,`academic_year_id`),
  KEY `student_promotions_requires_remedial_index` (`requires_remedial`),
  KEY `student_promotions_to_class_id_foreign` (`to_class_id`),
  KEY `student_promotions_evaluated_by_foreign` (`evaluated_by`),
  KEY `student_promotions_approved_by_foreign` (`approved_by`),
  CONSTRAINT `student_promotions_school_id_foreign` FOREIGN KEY (`school_id`) REFERENCES `schools` (`id`) ON DELETE CASCADE,
  CONSTRAINT `student_promotions_student_id_foreign` FOREIGN KEY (`student_id`) REFERENCES `students` (`id`) ON DELETE CASCADE,
  CONSTRAINT `student_promotions_academic_year_id_foreign` FOREIGN KEY (`academic_year_id`) REFERENCES `academic_years` (`id`) ON DELETE CASCADE,
  CONSTRAINT `student_promotions_from_class_id_foreign` FOREIGN KEY (`from_class_id`) REFERENCES `classes` (`id`) ON DELETE CASCADE,
  CONSTRAINT `student_promotions_to_class_id_foreign` FOREIGN KEY (`to_class_id`) REFERENCES `classes` (`id`) ON DELETE SET NULL,
  CONSTRAINT `student_promotions_evaluated_by_foreign` FOREIGN KEY (`evaluated_by`) REFERENCES `users` (`id`) ON DELETE SET NULL,
  CONSTRAINT `student_promotions_approved_by_foreign` FOREIGN KEY (`approved_by`) REFERENCES `users` (`id`) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `promotion_batches` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `school_id` BIGINT UNSIGNED NOT NULL,
  `academic_year_id` BIGINT UNSIGNED NOT NULL,
  `batch_name` VARCHAR(255) NOT NULL,
  `description` TEXT NULL,
  `status` ENUM('created','queued','processing','completed','failed') NOT NULL DEFAULT 'created',
  `total_students` INT NOT NULL DEFAULT 0,
  `processed_students` INT NOT NULL DEFAULT 0,
  `promoted_students` INT NOT NULL DEFAULT 0,
  `failed_students` INT NOT NULL DEFAULT 0,
  `pending_students` INT NOT NULL DEFAULT 0,
  `class_filters` JSON NULL,
  `target_class_ids` JSON NULL,
  `processing_log` JSON NULL,
  `error_log` TEXT NULL,
  `created_by` BIGINT UNSIGNED NOT NULL,
  `processed_by` BIGINT UNSIGNED NULL DEFAULT NULL,
  `processing_started_at` TIMESTAMP NULL DEFAULT NULL,
  `processing_completed_at` TIMESTAMP NULL DEFAULT NULL,
  `created_at` TIMESTAMP NULL DEFAULT NULL,
  `updated_at` TIMESTAMP NULL DEFAULT NULL,
  `deleted_at` TIMESTAMP NULL DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `promotion_batches_school_id_academic_year_id_index` (`school_id`,`academic_year_id`),
  KEY `promotion_batches_status_index` (`status`),
  KEY `promotion_batches_created_by_index` (`created_by`),
  KEY `promotion_batches_academic_year_id_foreign` (`academic_year_id`),
  KEY `promotion_batches_processed_by_foreign` (`processed_by`),
  CONSTRAINT `promotion_batches_school_id_foreign` FOREIGN KEY (`school_id`) REFERENCES `schools` (`id`) ON DELETE CASCADE,
  CONSTRAINT `promotion_batches_academic_year_id_foreign` FOREIGN KEY (`academic_year_id`) REFERENCES `academic_years` (`id`) ON DELETE CASCADE,
  CONSTRAINT `promotion_batches_created_by_foreign` FOREIGN KEY (`created_by`) REFERENCES `users` (`id`) ON DELETE CASCADE,
  CONSTRAINT `promotion_batches_processed_by_foreign` FOREIGN KEY (`processed_by`) REFERENCES `users` (`id`) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `class_promotion_mappings` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `school_id` BIGINT UNSIGNED NOT NULL,
  `from_class_id` BIGINT UNSIGNED NOT NULL,
  `to_class_id` BIGINT UNSIGNED NOT NULL,
  `promotion_order` INT NOT NULL DEFAULT 1,
  `is_active` TINYINT(1) NOT NULL DEFAULT 1,
  `mapping_name` VARCHAR(255) NULL DEFAULT NULL,
  `description` TEXT NULL,
  `created_at` TIMESTAMP NULL DEFAULT NULL,
  `updated_at` TIMESTAMP NULL DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `unique_school_class_mapping` (`school_id`,`from_class_id`,`to_class_id`),
  KEY `class_promotion_mappings_school_id_is_active_index` (`school_id`,`is_active`),
  KEY `class_promotion_mappings_from_class_id_index` (`from_class_id`),
  KEY `class_promotion_mappings_to_class_id_index` (`to_class_id`),
  KEY `class_promotion_mappings_promotion_order_index` (`promotion_order`),
  CONSTRAINT `class_promotion_mappings_school_id_foreign` FOREIGN KEY (`school_id`) REFERENCES `schools` (`id`) ON DELETE CASCADE,
  CONSTRAINT `class_promotion_mappings_from_class_id_foreign` FOREIGN KEY (`from_class_id`) REFERENCES `classes` (`id`) ON DELETE CASCADE,
  CONSTRAINT `class_promotion_mappings_to_class_id_foreign` FOREIGN KEY (`to_class_id`) REFERENCES `classes` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- =============================================================================
-- Student bulk import
-- =============================================================================

CREATE TABLE `student_imports` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `school_id` BIGINT UNSIGNED NOT NULL,
  `user_id` BIGINT UNSIGNED NOT NULL,
  `file_name` VARCHAR(255) NOT NULL,
  `file_path` VARCHAR(255) NOT NULL,
  `file_size` BIGINT UNSIGNED NOT NULL,
  `status` ENUM('pending','processing','completed','failed','cancelled') NOT NULL DEFAULT 'pending',
  `total_rows` INT NOT NULL DEFAULT 0,
  `processed_rows` INT NOT NULL DEFAULT 0,
  `success_count` INT NOT NULL DEFAULT 0,
  `failed_count` INT NOT NULL DEFAULT 0,
  `summary` JSON NULL,
  `started_at` TIMESTAMP NULL DEFAULT NULL,
  `completed_at` TIMESTAMP NULL DEFAULT NULL,
  `created_at` TIMESTAMP NULL DEFAULT NULL,
  `updated_at` TIMESTAMP NULL DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `student_imports_school_id_status_index` (`school_id`,`status`),
  KEY `student_imports_user_id_created_at_index` (`user_id`,`created_at`),
  CONSTRAINT `student_imports_school_id_foreign` FOREIGN KEY (`school_id`) REFERENCES `schools` (`id`) ON DELETE CASCADE,
  CONSTRAINT `student_imports_user_id_foreign` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `student_import_errors` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `student_import_id` BIGINT UNSIGNED NOT NULL,
  `row_number` INT NOT NULL,
  `row_data` JSON NOT NULL,
  `errors` JSON NOT NULL,
  `created_at` TIMESTAMP NULL DEFAULT NULL,
  `updated_at` TIMESTAMP NULL DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `student_import_errors_student_import_id_row_number_index` (`student_import_id`,`row_number`),
  CONSTRAINT `student_import_errors_student_import_id_foreign` FOREIGN KEY (`student_import_id`) REFERENCES `student_imports` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- =============================================================================
-- Gallery
-- =============================================================================

CREATE TABLE `gallery_albums` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `school_id` BIGINT UNSIGNED NOT NULL,
  `academic_year_id` BIGINT UNSIGNED NULL DEFAULT NULL,
  `class_id` BIGINT UNSIGNED NOT NULL,
  `event_id` BIGINT UNSIGNED NULL DEFAULT NULL,
  `created_by` BIGINT UNSIGNED NOT NULL,
  `title` VARCHAR(255) NOT NULL,
  `description` TEXT NULL,
  `event_date` DATE NOT NULL,
  `status` ENUM('active','inactive','archived') NOT NULL DEFAULT 'active',
  `media_count` INT NOT NULL DEFAULT 0,
  `cover_image` VARCHAR(255) NULL DEFAULT NULL,
  `is_public` TINYINT(1) NOT NULL DEFAULT 1,
  `visibility_settings` JSON NULL,
  `created_at` TIMESTAMP NULL DEFAULT NULL,
  `updated_at` TIMESTAMP NULL DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `gallery_albums_school_id_class_id_index` (`school_id`,`class_id`),
  KEY `gallery_albums_school_id_event_id_index` (`school_id`,`event_id`),
  KEY `gallery_albums_status_index` (`status`),
  KEY `gallery_albums_created_by_foreign` (`created_by`),
  KEY `gallery_albums_school_id_academic_year_id_index` (`school_id`,`academic_year_id`),
  CONSTRAINT `gallery_albums_school_id_foreign` FOREIGN KEY (`school_id`) REFERENCES `schools` (`id`) ON DELETE CASCADE,
  CONSTRAINT `gallery_albums_class_id_foreign` FOREIGN KEY (`class_id`) REFERENCES `classes` (`id`) ON DELETE CASCADE,
  CONSTRAINT `gallery_albums_event_id_foreign` FOREIGN KEY (`event_id`) REFERENCES `events` (`id`) ON DELETE CASCADE,
  CONSTRAINT `gallery_albums_created_by_foreign` FOREIGN KEY (`created_by`) REFERENCES `users` (`id`) ON DELETE CASCADE,
  CONSTRAINT `gallery_albums_academic_year_id_foreign` FOREIGN KEY (`academic_year_id`) REFERENCES `academic_years` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `gallery_media` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `album_id` BIGINT UNSIGNED NOT NULL,
  `uploaded_by` BIGINT UNSIGNED NOT NULL,
  `type` ENUM('photo','video') NOT NULL,
  `title` VARCHAR(255) NULL DEFAULT NULL,
  `description` TEXT NULL,
  `file_path` VARCHAR(255) NOT NULL,
  `file_name` VARCHAR(255) NOT NULL,
  `mime_type` VARCHAR(255) NOT NULL,
  `file_size` BIGINT NOT NULL,
  `thumbnail_path` VARCHAR(255) NULL DEFAULT NULL,
  `metadata` JSON NULL,
  `views_count` INT NOT NULL DEFAULT 0,
  `downloads_count` INT NOT NULL DEFAULT 0,
  `sort_order` INT NOT NULL DEFAULT 0,
  `is_featured` TINYINT(1) NOT NULL DEFAULT 0,
  `status` ENUM('active','processing','failed','archived') NOT NULL DEFAULT 'active',
  `created_at` TIMESTAMP NULL DEFAULT NULL,
  `updated_at` TIMESTAMP NULL DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `gallery_media_album_id_type_index` (`album_id`,`type`),
  KEY `gallery_media_status_index` (`status`),
  KEY `gallery_media_is_featured_index` (`is_featured`),
  KEY `gallery_media_uploaded_by_foreign` (`uploaded_by`),
  CONSTRAINT `gallery_media_album_id_foreign` FOREIGN KEY (`album_id`) REFERENCES `gallery_albums` (`id`) ON DELETE CASCADE,
  CONSTRAINT `gallery_media_uploaded_by_foreign` FOREIGN KEY (`uploaded_by`) REFERENCES `users` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- =============================================================================
-- Notifications
-- =============================================================================

CREATE TABLE `notifications` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `school_id` BIGINT UNSIGNED NOT NULL,
  `type` VARCHAR(255) NOT NULL,
  `priority` ENUM('low','normal','high','urgent') NOT NULL DEFAULT 'normal',
  `title` VARCHAR(255) NOT NULL,
  `message` TEXT NOT NULL,
  `data` JSON NULL,
  `sender_id` BIGINT UNSIGNED NULL DEFAULT NULL,
  `sender_type` VARCHAR(255) NULL DEFAULT NULL,
  `target_type` VARCHAR(255) NOT NULL,
  `target_ids` JSON NULL,
  `target_classes` JSON NULL,
  `target_grades` JSON NULL,
  `firebase_tokens` JSON NULL,
  `firebase_message_id` VARCHAR(255) NULL DEFAULT NULL,
  `firebase_response` JSON NULL,
  `status` ENUM('draft','scheduled','pending','sending','sent','failed','partial') NOT NULL DEFAULT 'pending',
  `total_recipients` INT NOT NULL DEFAULT 0,
  `successful_sends` INT NOT NULL DEFAULT 0,
  `failed_sends` INT NOT NULL DEFAULT 0,
  `scheduled_at` TIMESTAMP NULL DEFAULT NULL,
  `sent_at` TIMESTAMP NULL DEFAULT NULL,
  `expires_at` TIMESTAMP NULL DEFAULT NULL,
  `is_urgent` TINYINT(1) NOT NULL DEFAULT 0,
  `requires_acknowledgment` TINYINT(1) NOT NULL DEFAULT 0,
  `is_broadcast` TINYINT(1) NOT NULL DEFAULT 0,
  `image_url` VARCHAR(255) NULL DEFAULT NULL,
  `action_url` VARCHAR(255) NULL DEFAULT NULL,
  `created_at` TIMESTAMP NULL DEFAULT NULL,
  `updated_at` TIMESTAMP NULL DEFAULT NULL,
  `deleted_at` TIMESTAMP NULL DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `notifications_school_id_type_index` (`school_id`,`type`),
  KEY `notifications_school_id_target_type_index` (`school_id`,`target_type`),
  KEY `notifications_school_id_status_index` (`school_id`,`status`),
  KEY `notifications_scheduled_at_status_index` (`scheduled_at`,`status`),
  KEY `notifications_school_id_priority_index` (`school_id`,`priority`),
  KEY `notifications_sender_id_foreign` (`sender_id`),
  CONSTRAINT `notifications_school_id_foreign` FOREIGN KEY (`school_id`) REFERENCES `schools` (`id`) ON DELETE CASCADE,
  CONSTRAINT `notifications_sender_id_foreign` FOREIGN KEY (`sender_id`) REFERENCES `users` (`id`) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `notification_deliveries` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `notification_id` BIGINT UNSIGNED NOT NULL,
  `user_id` BIGINT UNSIGNED NOT NULL,
  `firebase_token` VARCHAR(255) NULL DEFAULT NULL,
  `status` ENUM('pending','sent','delivered','failed','read','acknowledged') NOT NULL DEFAULT 'pending',
  `error_message` TEXT NULL,
  `retry_count` INT NOT NULL DEFAULT 0,
  `last_retry_at` TIMESTAMP NULL DEFAULT NULL,
  `firebase_response` JSON NULL,
  `sent_at` TIMESTAMP NULL DEFAULT NULL,
  `delivered_at` TIMESTAMP NULL DEFAULT NULL,
  `read_at` TIMESTAMP NULL DEFAULT NULL,
  `acknowledged_at` TIMESTAMP NULL DEFAULT NULL,
  `created_at` TIMESTAMP NULL DEFAULT NULL,
  `updated_at` TIMESTAMP NULL DEFAULT NULL,
  `deleted_at` TIMESTAMP NULL DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `notification_deliveries_notification_id_user_id_index` (`notification_id`,`user_id`),
  KEY `notification_deliveries_user_id_status_index` (`user_id`,`status`),
  KEY `notification_deliveries_firebase_token_index` (`firebase_token`),
  CONSTRAINT `notification_deliveries_notification_id_foreign` FOREIGN KEY (`notification_id`) REFERENCES `notifications` (`id`) ON DELETE CASCADE,
  CONSTRAINT `notification_deliveries_user_id_foreign` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- The standalone UNIQUE on device_id was dropped by 2025_10_15_173412;
-- only the (user_id, device_id) composite unique remains.
CREATE TABLE `user_device_tokens` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `user_id` BIGINT UNSIGNED NOT NULL,
  `device_id` VARCHAR(255) NOT NULL,
  `firebase_token` VARCHAR(255) NOT NULL,
  `device_type` VARCHAR(255) NULL DEFAULT NULL,
  `app_version` VARCHAR(255) NULL DEFAULT NULL,
  `device_name` VARCHAR(255) NULL DEFAULT NULL,
  `is_active` TINYINT(1) NOT NULL DEFAULT 1,
  `last_used_at` TIMESTAMP NULL DEFAULT NULL,
  `created_at` TIMESTAMP NULL DEFAULT NULL,
  `updated_at` TIMESTAMP NULL DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `user_device_tokens_user_id_device_id_unique` (`user_id`,`device_id`),
  KEY `user_device_tokens_user_id_is_active_index` (`user_id`,`is_active`),
  KEY `user_device_tokens_firebase_token_index` (`firebase_token`),
  CONSTRAINT `user_device_tokens_user_id_foreign` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `contact_submissions` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `full_name` VARCHAR(255) NOT NULL,
  `email` VARCHAR(255) NOT NULL,
  `school_name` VARCHAR(255) NOT NULL,
  `user_role` ENUM('Teacher','Principal','Administrator','IT Manager','Other') NOT NULL,
  `total_students` VARCHAR(255) NULL DEFAULT NULL,
  `message` TEXT NULL,
  `ip_address` VARCHAR(255) NOT NULL,
  `user_agent` VARCHAR(255) NULL DEFAULT NULL,
  `status` ENUM('pending','contacted','demo_scheduled','converted','spam') NOT NULL DEFAULT 'pending',
  `contacted_at` TIMESTAMP NULL DEFAULT NULL,
  `notes` TEXT NULL,
  `spam_score` JSON NULL,
  `created_at` TIMESTAMP NULL DEFAULT NULL,
  `updated_at` TIMESTAMP NULL DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `contact_submissions_status_created_at_index` (`status`,`created_at`),
  KEY `contact_submissions_email_index` (`email`),
  KEY `contact_submissions_ip_address_index` (`ip_address`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- =============================================================================
-- Fees
-- =============================================================================

CREATE TABLE `master_fee_components` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `name` VARCHAR(255) NOT NULL,
  `description` VARCHAR(255) NULL DEFAULT NULL,
  `category` VARCHAR(255) NOT NULL DEFAULT 'academic',
  `is_required` TINYINT(1) NOT NULL DEFAULT 1,
  `default_frequency` ENUM('Monthly','Quarterly','Yearly','One-Time') NOT NULL DEFAULT 'Monthly',
  `is_active` TINYINT(1) NOT NULL DEFAULT 1,
  `created_at` TIMESTAMP NULL DEFAULT NULL,
  `updated_at` TIMESTAMP NULL DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `master_fee_components_name_unique` (`name`),
  KEY `master_fee_components_category_is_active_index` (`category`,`is_active`),
  KEY `master_fee_components_is_required_index` (`is_required`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `fee_structures` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `school_id` BIGINT UNSIGNED NOT NULL,
  `class_id` BIGINT UNSIGNED NOT NULL,
  `academic_year_id` BIGINT UNSIGNED NOT NULL,
  `name` VARCHAR(255) NOT NULL,
  `description` TEXT NULL,
  `created_at` TIMESTAMP NULL DEFAULT NULL,
  `updated_at` TIMESTAMP NULL DEFAULT NULL,
  `deleted_at` TIMESTAMP NULL DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `fee_structures_school_id_class_id_academic_year_id_index` (`school_id`,`class_id`,`academic_year_id`),
  KEY `fee_structures_class_id_foreign` (`class_id`),
  KEY `fee_structures_academic_year_id_foreign` (`academic_year_id`),
  CONSTRAINT `fee_structures_school_id_foreign` FOREIGN KEY (`school_id`) REFERENCES `schools` (`id`) ON DELETE CASCADE,
  CONSTRAINT `fee_structures_class_id_foreign` FOREIGN KEY (`class_id`) REFERENCES `classes` (`id`) ON DELETE CASCADE,
  CONSTRAINT `fee_structures_academic_year_id_foreign` FOREIGN KEY (`academic_year_id`) REFERENCES `academic_years` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- component_name was originally an ENUM; 2025_09_09_000003 relaxed it to a
-- nullable VARCHAR and introduced master_component_id + custom_name.
-- 'One-Time' was appended to frequency by 2025_09_09_220706 but has NO branch
-- in the installment generator (defect A8).
CREATE TABLE `fee_structure_components` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `fee_structure_id` BIGINT UNSIGNED NOT NULL,
  `master_component_id` BIGINT UNSIGNED NULL DEFAULT NULL,
  `component_name` VARCHAR(255) NULL DEFAULT NULL,
  `custom_name` VARCHAR(255) NULL DEFAULT NULL,
  `amount` DECIMAL(10,2) NOT NULL,
  `frequency` ENUM('Monthly','Quarterly','Yearly','One-Time') NOT NULL,
  `is_required` TINYINT(1) NOT NULL DEFAULT 1,
  `created_at` TIMESTAMP NULL DEFAULT NULL,
  `updated_at` TIMESTAMP NULL DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `unique_master_component_per_structure` (`fee_structure_id`,`master_component_id`),
  KEY `fee_structure_components_fee_structure_id_component_name_index` (`fee_structure_id`,`component_name`),
  KEY `fee_structure_components_master_component_id_index` (`master_component_id`),
  CONSTRAINT `fee_structure_components_fee_structure_id_foreign` FOREIGN KEY (`fee_structure_id`) REFERENCES `fee_structures` (`id`) ON DELETE CASCADE,
  CONSTRAINT `fee_structure_components_master_component_id_foreign` FOREIGN KEY (`master_component_id`) REFERENCES `master_fee_components` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `student_fee_plans` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `school_id` BIGINT UNSIGNED NOT NULL,
  `student_id` BIGINT UNSIGNED NOT NULL,
  `fee_structure_id` BIGINT UNSIGNED NOT NULL,
  `start_date` DATE NOT NULL,
  `end_date` DATE NULL DEFAULT NULL,
  `is_active` TINYINT(1) NOT NULL DEFAULT 1,
  `created_at` TIMESTAMP NULL DEFAULT NULL,
  `updated_at` TIMESTAMP NULL DEFAULT NULL,
  `deleted_at` TIMESTAMP NULL DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `student_fee_plan_unique` (`school_id`,`student_id`,`fee_structure_id`),
  KEY `student_fee_plans_school_id_student_id_index` (`school_id`,`student_id`),
  KEY `student_fee_plans_fee_structure_id_is_active_index` (`fee_structure_id`,`is_active`),
  KEY `student_fee_plans_student_id_foreign` (`student_id`),
  CONSTRAINT `student_fee_plans_school_id_foreign` FOREIGN KEY (`school_id`) REFERENCES `schools` (`id`) ON DELETE CASCADE,
  CONSTRAINT `student_fee_plans_student_id_foreign` FOREIGN KEY (`student_id`) REFERENCES `students` (`id`) ON DELETE CASCADE,
  CONSTRAINT `student_fee_plans_fee_structure_id_foreign` FOREIGN KEY (`fee_structure_id`) REFERENCES `fee_structures` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `student_fee_plan_components` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `student_fee_plan_id` BIGINT UNSIGNED NOT NULL,
  `component_id` BIGINT UNSIGNED NOT NULL,
  `is_active` TINYINT(1) NOT NULL DEFAULT 1,
  `custom_amount` DECIMAL(10,2) NULL DEFAULT NULL,
  `created_at` TIMESTAMP NULL DEFAULT NULL,
  `updated_at` TIMESTAMP NULL DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `sfpc_plan_component_idx` (`student_fee_plan_id`,`component_id`),
  KEY `student_fee_plan_components_component_id_foreign` (`component_id`),
  CONSTRAINT `student_fee_plan_components_student_fee_plan_id_foreign` FOREIGN KEY (`student_fee_plan_id`) REFERENCES `student_fee_plans` (`id`) ON DELETE CASCADE,
  CONSTRAINT `student_fee_plan_components_component_id_foreign` FOREIGN KEY (`component_id`) REFERENCES `fee_structure_components` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `fee_installments` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `school_id` BIGINT UNSIGNED NOT NULL,
  `student_fee_plan_id` BIGINT UNSIGNED NOT NULL,
  `component_id` BIGINT UNSIGNED NOT NULL,
  `installment_no` INT NOT NULL,
  `due_date` DATE NOT NULL,
  `amount` DECIMAL(10,2) NOT NULL,
  `status` ENUM('Pending','Paid','Overdue') NOT NULL DEFAULT 'Pending',
  `paid_amount` DECIMAL(10,2) NOT NULL DEFAULT 0.00,
  `created_at` TIMESTAMP NULL DEFAULT NULL,
  `updated_at` TIMESTAMP NULL DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `fi_school_plan_status_idx` (`school_id`,`student_fee_plan_id`,`status`),
  KEY `fi_due_date_status_idx` (`due_date`,`status`),
  KEY `fee_installments_component_id_foreign` (`component_id`),
  KEY `fee_installments_student_fee_plan_id_foreign` (`student_fee_plan_id`),
  KEY `idx_fee_installments_due_status` (`due_date`,`status`),
  CONSTRAINT `fee_installments_school_id_foreign` FOREIGN KEY (`school_id`) REFERENCES `schools` (`id`) ON DELETE CASCADE,
  CONSTRAINT `fee_installments_student_fee_plan_id_foreign` FOREIGN KEY (`student_fee_plan_id`) REFERENCES `student_fee_plans` (`id`) ON DELETE CASCADE,
  CONSTRAINT `fee_installments_component_id_foreign` FOREIGN KEY (`component_id`) REFERENCES `fee_structure_components` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- LIVE payment path (FeeManagementController).
CREATE TABLE `payments` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `school_id` BIGINT UNSIGNED NOT NULL,
  `student_id` BIGINT UNSIGNED NOT NULL,
  `amount` DECIMAL(10,2) NOT NULL,
  `method` ENUM('Cash','UPI','Card','BankTransfer') NOT NULL,
  `date` DATETIME NOT NULL,
  `status` ENUM('Success','Failed','Pending') NOT NULL DEFAULT 'Success',
  `transaction_id` VARCHAR(255) NULL DEFAULT NULL,
  `notes` TEXT NULL,
  `created_at` TIMESTAMP NULL DEFAULT NULL,
  `updated_at` TIMESTAMP NULL DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `payments_school_id_student_id_status_index` (`school_id`,`student_id`,`status`),
  KEY `payments_date_status_index` (`date`,`status`),
  KEY `payments_student_id_foreign` (`student_id`),
  CONSTRAINT `payments_school_id_foreign` FOREIGN KEY (`school_id`) REFERENCES `schools` (`id`) ON DELETE CASCADE,
  CONSTRAINT `payments_student_id_foreign` FOREIGN KEY (`student_id`) REFERENCES `students` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `payment_allocations` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `payment_id` BIGINT UNSIGNED NOT NULL,
  `installment_id` BIGINT UNSIGNED NOT NULL,
  `amount` DECIMAL(10,2) NOT NULL,
  `created_at` TIMESTAMP NULL DEFAULT NULL,
  `updated_at` TIMESTAMP NULL DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `payment_allocations_payment_id_installment_id_index` (`payment_id`,`installment_id`),
  KEY `payment_allocations_installment_id_foreign` (`installment_id`),
  CONSTRAINT `payment_allocations_payment_id_foreign` FOREIGN KEY (`payment_id`) REFERENCES `payments` (`id`) ON DELETE CASCADE,
  CONSTRAINT `payment_allocations_installment_id_foreign` FOREIGN KEY (`installment_id`) REFERENCES `fee_installments` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- LEGACY payment path (A3). Tables exist; routes are commented out in
-- routes/admin.php. Mapped read-only so historical rows stay accessible.
CREATE TABLE `fee_payments` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `school_id` BIGINT UNSIGNED NOT NULL,
  `student_id` BIGINT UNSIGNED NOT NULL,
  `fee_installment_id` BIGINT UNSIGNED NOT NULL,
  `amount` DECIMAL(10,2) NOT NULL,
  `payment_date` DATE NOT NULL,
  `payment_method` ENUM('Cash','Bank Transfer','Cheque','Card','Online','UPI') NOT NULL,
  `transaction_id` VARCHAR(255) NULL DEFAULT NULL,
  `reference_number` VARCHAR(255) NULL DEFAULT NULL,
  `received_by` BIGINT UNSIGNED NOT NULL,
  `receipt_number` VARCHAR(255) NOT NULL,
  `notes` TEXT NULL,
  `status` ENUM('Pending','Completed','Failed','Refunded') NOT NULL DEFAULT 'Completed',
  `created_at` TIMESTAMP NULL DEFAULT NULL,
  `updated_at` TIMESTAMP NULL DEFAULT NULL,
  `deleted_at` TIMESTAMP NULL DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `fee_payments_receipt_number_unique` (`receipt_number`),
  KEY `fp_school_student_idx` (`school_id`,`student_id`),
  KEY `fp_installment_status_idx` (`fee_installment_id`,`status`),
  KEY `fp_receipt_number_idx` (`receipt_number`),
  KEY `fee_payments_received_by_foreign` (`received_by`),
  KEY `idx_fee_payments_date_status` (`payment_date`,`status`),
  KEY `idx_fee_payments_student_status` (`student_id`,`status`),
  CONSTRAINT `fee_payments_school_id_foreign` FOREIGN KEY (`school_id`) REFERENCES `schools` (`id`) ON DELETE CASCADE,
  CONSTRAINT `fee_payments_student_id_foreign` FOREIGN KEY (`student_id`) REFERENCES `students` (`id`) ON DELETE CASCADE,
  CONSTRAINT `fee_payments_fee_installment_id_foreign` FOREIGN KEY (`fee_installment_id`) REFERENCES `fee_installments` (`id`) ON DELETE CASCADE,
  CONSTRAINT `fee_payments_received_by_foreign` FOREIGN KEY (`received_by`) REFERENCES `users` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `fee_allocations` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `school_id` BIGINT UNSIGNED NOT NULL,
  `fee_payment_id` BIGINT UNSIGNED NOT NULL,
  `fee_installment_id` BIGINT UNSIGNED NOT NULL,
  `amount` DECIMAL(10,2) NOT NULL,
  `created_at` TIMESTAMP NULL DEFAULT NULL,
  `updated_at` TIMESTAMP NULL DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `fa_school_payment_idx` (`school_id`,`fee_payment_id`),
  KEY `fa_installment_idx` (`fee_installment_id`),
  CONSTRAINT `fee_allocations_school_id_foreign` FOREIGN KEY (`school_id`) REFERENCES `schools` (`id`) ON DELETE CASCADE,
  CONSTRAINT `fee_allocations_fee_payment_id_foreign` FOREIGN KEY (`fee_payment_id`) REFERENCES `fee_payments` (`id`) ON DELETE CASCADE,
  CONSTRAINT `fee_allocations_fee_installment_id_foreign` FOREIGN KEY (`fee_installment_id`) REFERENCES `fee_installments` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- =============================================================================
-- Camera monitoring
-- =============================================================================

CREATE TABLE `school_cameras` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `school_id` BIGINT UNSIGNED NOT NULL,
  `room_id` BIGINT UNSIGNED NULL DEFAULT NULL,
  `camera_name` VARCHAR(255) NOT NULL,
  `camera_type` ENUM('classroom','playground','library','cafeteria','laboratory','auditorium','entrance','other') NOT NULL,
  `description` TEXT NULL,
  `stream_url` VARCHAR(255) NOT NULL,
  `rtmp_url` VARCHAR(255) NULL DEFAULT NULL,
  `thumbnail_url` VARCHAR(255) NULL DEFAULT NULL,
  `status` ENUM('active','inactive','maintenance','offline') NOT NULL DEFAULT 'active',
  `privacy_level` ENUM('public','restricted','private','disabled') NOT NULL DEFAULT 'restricted',
  `settings` JSON NULL,
  `installation_date` TIMESTAMP NOT NULL,
  `location_description` VARCHAR(255) NULL DEFAULT NULL,
  `latitude` DECIMAL(10,8) NULL DEFAULT NULL,
  `longitude` DECIMAL(11,8) NULL DEFAULT NULL,
  `created_at` TIMESTAMP NULL DEFAULT NULL,
  `updated_at` TIMESTAMP NULL DEFAULT NULL,
  `deleted_at` TIMESTAMP NULL DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `school_cameras_school_id_status_index` (`school_id`,`status`),
  KEY `school_cameras_school_id_privacy_level_index` (`school_id`,`privacy_level`),
  KEY `school_cameras_room_id_index` (`room_id`),
  CONSTRAINT `school_cameras_school_id_foreign` FOREIGN KEY (`school_id`) REFERENCES `schools` (`id`) ON DELETE CASCADE,
  CONSTRAINT `school_cameras_room_id_foreign` FOREIGN KEY (`room_id`) REFERENCES `classes` (`id`) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- NOTE: parent_id references users(id), NOT parents(id).
CREATE TABLE `camera_permissions` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `school_id` BIGINT UNSIGNED NOT NULL,
  `camera_id` BIGINT UNSIGNED NOT NULL,
  `parent_id` BIGINT UNSIGNED NOT NULL,
  `student_id` BIGINT UNSIGNED NOT NULL,
  `access_granted` TINYINT(1) NOT NULL DEFAULT 0,
  `access_start_time` TIMESTAMP NULL DEFAULT NULL,
  `access_end_time` TIMESTAMP NULL DEFAULT NULL,
  `permission_type` ENUM('permanent','temporary','scheduled') NOT NULL DEFAULT 'permanent',
  `schedule_settings` JSON NULL,
  `justification` TEXT NULL,
  `request_status` ENUM('pending','approved','rejected','expired') NOT NULL DEFAULT 'pending',
  `approved_by` BIGINT UNSIGNED NULL DEFAULT NULL,
  `approved_at` TIMESTAMP NULL DEFAULT NULL,
  `rejection_reason` TEXT NULL,
  `created_at` TIMESTAMP NULL DEFAULT NULL,
  `updated_at` TIMESTAMP NULL DEFAULT NULL,
  `deleted_at` TIMESTAMP NULL DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `unique_camera_parent_student` (`camera_id`,`parent_id`,`student_id`),
  KEY `camera_permissions_school_id_parent_id_index` (`school_id`,`parent_id`),
  KEY `camera_permissions_camera_id_access_granted_index` (`camera_id`,`access_granted`),
  KEY `camera_permissions_student_id_access_granted_index` (`student_id`,`access_granted`),
  KEY `camera_permissions_request_status_index` (`request_status`),
  KEY `camera_permissions_approved_by_foreign` (`approved_by`),
  CONSTRAINT `camera_permissions_school_id_foreign` FOREIGN KEY (`school_id`) REFERENCES `schools` (`id`) ON DELETE CASCADE,
  CONSTRAINT `camera_permissions_camera_id_foreign` FOREIGN KEY (`camera_id`) REFERENCES `school_cameras` (`id`) ON DELETE CASCADE,
  CONSTRAINT `camera_permissions_parent_id_foreign` FOREIGN KEY (`parent_id`) REFERENCES `users` (`id`) ON DELETE CASCADE,
  CONSTRAINT `camera_permissions_student_id_foreign` FOREIGN KEY (`student_id`) REFERENCES `students` (`id`) ON DELETE CASCADE,
  CONSTRAINT `camera_permissions_approved_by_foreign` FOREIGN KEY (`approved_by`) REFERENCES `users` (`id`) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `camera_access_logs` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `camera_id` BIGINT UNSIGNED NOT NULL,
  `parent_id` BIGINT UNSIGNED NOT NULL,
  `student_id` BIGINT UNSIGNED NULL DEFAULT NULL,
  `access_start_time` TIMESTAMP NOT NULL,
  `access_end_time` TIMESTAMP NULL DEFAULT NULL,
  `duration_seconds` INT NULL DEFAULT NULL,
  `ip_address` VARCHAR(45) NOT NULL,
  `user_agent` VARCHAR(255) NULL DEFAULT NULL,
  `device_type` VARCHAR(255) NULL DEFAULT NULL,
  `access_result` ENUM('success','denied','error','timeout') NOT NULL DEFAULT 'success',
  `error_message` TEXT NULL,
  `session_metadata` JSON NULL,
  `created_at` TIMESTAMP NULL DEFAULT NULL,
  `updated_at` TIMESTAMP NULL DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `camera_access_logs_camera_id_access_start_time_index` (`camera_id`,`access_start_time`),
  KEY `camera_access_logs_parent_id_access_start_time_index` (`parent_id`,`access_start_time`),
  KEY `camera_access_logs_student_id_access_start_time_index` (`student_id`,`access_start_time`),
  KEY `camera_access_logs_access_result_index` (`access_result`),
  CONSTRAINT `camera_access_logs_camera_id_foreign` FOREIGN KEY (`camera_id`) REFERENCES `school_cameras` (`id`) ON DELETE CASCADE,
  CONSTRAINT `camera_access_logs_parent_id_foreign` FOREIGN KEY (`parent_id`) REFERENCES `users` (`id`) ON DELETE CASCADE,
  CONSTRAINT `camera_access_logs_student_id_foreign` FOREIGN KEY (`student_id`) REFERENCES `students` (`id`) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE `camera_schedules` (
  `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `camera_id` BIGINT UNSIGNED NOT NULL,
  `schedule_name` VARCHAR(255) NOT NULL,
  `day_of_week` ENUM('monday','tuesday','wednesday','thursday','friday','saturday','sunday') NOT NULL,
  `start_time` TIME NOT NULL,
  `end_time` TIME NOT NULL,
  `is_active` TINYINT(1) NOT NULL DEFAULT 1,
  `schedule_type` ENUM('active','restricted','maintenance') NOT NULL DEFAULT 'active',
  `description` TEXT NULL,
  `created_at` TIMESTAMP NULL DEFAULT NULL,
  `updated_at` TIMESTAMP NULL DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `camera_schedules_camera_id_day_of_week_is_active_index` (`camera_id`,`day_of_week`,`is_active`),
  KEY `camera_schedules_schedule_type_index` (`schedule_type`),
  CONSTRAINT `camera_schedules_camera_id_foreign` FOREIGN KEY (`camera_id`) REFERENCES `school_cameras` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

SET FOREIGN_KEY_CHECKS = 1;
