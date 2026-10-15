-- =============================================================================
-- V4 — Convert ENUM columns to VARCHAR
-- =============================================================================
-- The Laravel baseline (V1) and the runtime tables (V2) declare 48 columns as
-- MySQL ENUM. Every one of them is mapped in Java by an AttributeConverter that
-- reads and writes the exact string label (e.g. AssessmentStatus.IN_PROGRESS
-- <-> 'in_progress'), so JPA sees a String and Hibernate expects VARCHAR. The
-- JDBC driver reports ENUM as Types#CHAR, which makes `ddl-auto: validate`
-- abort at startup:
--
--   Schema-validation: wrong column type encountered in column [status] in
--   table [assessments]; found [enum (Types#CHAR)], but expecting
--   [varchar(255) (Types#VARCHAR)]
--
-- Converting ENUM -> VARCHAR is value-preserving: MySQL rewrites each row to
-- its enum label, which is byte-for-byte what the converters already emit. No
-- row is read or rewritten by the application, nullability, defaults and
-- indexes are all retained, and nothing is dropped (Rule 7).
--
-- VARCHAR(32) rather than Hibernate's default 255: the longest label in use is
-- 22 characters ('conditionally_promoted'), and 42 of these columns sit inside
-- indexes where a utf8mb4 VARCHAR(255) would reserve 1020 bytes of key space
-- per column. Hibernate's validator compares JDBC type codes and does not
-- check length, so a tighter column still validates.
--
-- V1 and V2 are left untouched on purpose — editing an applied migration would
-- break Flyway's checksum validation on every already-migrated database.
-- =============================================================================

ALTER TABLE `academic_years` MODIFY COLUMN `status` VARCHAR(32) NOT NULL DEFAULT 'upcoming';
ALTER TABLE `activity_logs` MODIFY COLUMN `severity` VARCHAR(32) NOT NULL DEFAULT 'info';
ALTER TABLE `admin_menus` MODIFY COLUMN `type` VARCHAR(32) NOT NULL;
ALTER TABLE `assessment_results` MODIFY COLUMN `result_status` VARCHAR(32) NOT NULL DEFAULT 'pass';
ALTER TABLE `assessments` MODIFY COLUMN `status` VARCHAR(32) NOT NULL DEFAULT 'scheduled';
ALTER TABLE `assignment_submissions` MODIFY COLUMN `status` VARCHAR(32) NOT NULL DEFAULT 'pending';
ALTER TABLE `assignments` MODIFY COLUMN `status` VARCHAR(32) NOT NULL DEFAULT 'draft';
ALTER TABLE `assignments` MODIFY COLUMN `type` VARCHAR(32) NOT NULL DEFAULT 'homework';
ALTER TABLE `attendances` MODIFY COLUMN `status` VARCHAR(32) NOT NULL;
ALTER TABLE `camera_access_logs` MODIFY COLUMN `access_result` VARCHAR(32) NOT NULL DEFAULT 'success';
ALTER TABLE `camera_permissions` MODIFY COLUMN `permission_type` VARCHAR(32) NOT NULL DEFAULT 'permanent';
ALTER TABLE `camera_permissions` MODIFY COLUMN `request_status` VARCHAR(32) NOT NULL DEFAULT 'pending';
ALTER TABLE `camera_schedules` MODIFY COLUMN `day_of_week` VARCHAR(32) NOT NULL;
ALTER TABLE `camera_schedules` MODIFY COLUMN `schedule_type` VARCHAR(32) NOT NULL DEFAULT 'active';
ALTER TABLE `class_schedules` MODIFY COLUMN `day_of_week` VARCHAR(32) NOT NULL;
ALTER TABLE `class_student` MODIFY COLUMN `enrollment_type` VARCHAR(32) NOT NULL DEFAULT 'new_admission';
ALTER TABLE `contact_submissions` MODIFY COLUMN `status` VARCHAR(32) NOT NULL DEFAULT 'pending';
ALTER TABLE `contact_submissions` MODIFY COLUMN `user_role` VARCHAR(32) NOT NULL;
ALTER TABLE `events` MODIFY COLUMN `priority` VARCHAR(32) NOT NULL DEFAULT 'medium';
ALTER TABLE `events` MODIFY COLUMN `recurrence_type` VARCHAR(32) NULL DEFAULT NULL;
ALTER TABLE `events` MODIFY COLUMN `type` VARCHAR(32) NOT NULL;
ALTER TABLE `fee_installments` MODIFY COLUMN `status` VARCHAR(32) NOT NULL DEFAULT 'Pending';
ALTER TABLE `fee_payments` MODIFY COLUMN `payment_method` VARCHAR(32) NOT NULL;
ALTER TABLE `fee_payments` MODIFY COLUMN `status` VARCHAR(32) NOT NULL DEFAULT 'Completed';
ALTER TABLE `fee_structure_components` MODIFY COLUMN `frequency` VARCHAR(32) NOT NULL;
ALTER TABLE `gallery_albums` MODIFY COLUMN `status` VARCHAR(32) NOT NULL DEFAULT 'active';
ALTER TABLE `gallery_media` MODIFY COLUMN `status` VARCHAR(32) NOT NULL DEFAULT 'active';
ALTER TABLE `gallery_media` MODIFY COLUMN `type` VARCHAR(32) NOT NULL;
ALTER TABLE `job_queue` MODIFY COLUMN `status` VARCHAR(32) NOT NULL DEFAULT 'PENDING';
ALTER TABLE `master_fee_components` MODIFY COLUMN `default_frequency` VARCHAR(32) NOT NULL DEFAULT 'Monthly';
ALTER TABLE `notification_deliveries` MODIFY COLUMN `status` VARCHAR(32) NOT NULL DEFAULT 'pending';
ALTER TABLE `notifications` MODIFY COLUMN `priority` VARCHAR(32) NOT NULL DEFAULT 'normal';
ALTER TABLE `notifications` MODIFY COLUMN `status` VARCHAR(32) NOT NULL DEFAULT 'pending';
ALTER TABLE `parents` MODIFY COLUMN `gender` VARCHAR(32) NOT NULL;
ALTER TABLE `payments` MODIFY COLUMN `method` VARCHAR(32) NOT NULL;
ALTER TABLE `payments` MODIFY COLUMN `status` VARCHAR(32) NOT NULL DEFAULT 'Success';
ALTER TABLE `promotion_batches` MODIFY COLUMN `status` VARCHAR(32) NOT NULL DEFAULT 'created';
ALTER TABLE `school_cameras` MODIFY COLUMN `camera_type` VARCHAR(32) NOT NULL;
ALTER TABLE `school_cameras` MODIFY COLUMN `privacy_level` VARCHAR(32) NOT NULL DEFAULT 'restricted';
ALTER TABLE `school_cameras` MODIFY COLUMN `status` VARCHAR(32) NOT NULL DEFAULT 'active';
ALTER TABLE `school_modules` MODIFY COLUMN `status` VARCHAR(32) NOT NULL DEFAULT 'trial';
ALTER TABLE `student_imports` MODIFY COLUMN `status` VARCHAR(32) NOT NULL DEFAULT 'pending';
ALTER TABLE `student_promotions` MODIFY COLUMN `promotion_status` VARCHAR(32) NOT NULL DEFAULT 'pending';
ALTER TABLE `student_promotions` MODIFY COLUMN `remedial_status` VARCHAR(32) NOT NULL DEFAULT 'not_required';
ALTER TABLE `students` MODIFY COLUMN `gender` VARCHAR(32) NOT NULL;
ALTER TABLE `teachers` MODIFY COLUMN `gender` VARCHAR(32) NOT NULL;
ALTER TABLE `unit_test_results` MODIFY COLUMN `result_status` VARCHAR(32) NOT NULL DEFAULT 'pass';
ALTER TABLE `users` MODIFY COLUMN `user_type` VARCHAR(32) NOT NULL;
