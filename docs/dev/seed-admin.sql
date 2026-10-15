-- =============================================================================
-- Local development seed — two accounts for smoke-testing the API.
-- =============================================================================
-- Deliberately NOT a Flyway migration: db/migration runs on every environment,
-- and this must never reach one that is not a developer's own machine.
--
-- Run it by hand against a local database:
--   mysql -u root -p schoolsaavy < docs/dev/seed-admin.sql
--
--   super_admin  — platform scope. Creates and lists schools, but has NO school
--                  context, so school-scoped routes answer 500
--                  MISSING_TENANT_CONTEXT for it. That is correct behaviour.
--   school_admin — scoped to one school via school_admins, which is how
--                  TenantResolver derives the tenant. Use this one for
--                  academic years, classes, students, fees and so on.
--
-- Credentials are in docs/dev/login.json and docs/dev/login-school-admin.json,
-- which the smoke-test curls post with --data @.
--
-- The hash is bcrypt cost 12, matching schoolsaavy.auth.bcrypt-rounds, so the
-- application verifies it exactly as it would a password it had written itself.
-- Both accounts share one password; these are throwaway local values.
-- =============================================================================

INSERT INTO users (name, email, user_type, is_active, password, created_at, updated_at)
VALUES ('Local Dev Admin', 'dev-admin@schoolsaavy.test', 'super_admin', 1,
        '$2a$12$Wfni2wIaYJGKIfokMqHdEedH1WgXvkqcSFa0WFL1FLbrFIFL92uza', NOW(), NOW())
ON DUPLICATE KEY UPDATE password = VALUES(password), is_active = 1;

INSERT INTO users (name, email, user_type, is_active, password, created_at, updated_at)
VALUES ('Local School Admin', 'dev-school@schoolsaavy.test', 'school_admin', 1,
        '$2a$12$Wfni2wIaYJGKIfokMqHdEedH1WgXvkqcSFa0WFL1FLbrFIFL92uza', NOW(), NOW())
ON DUPLICATE KEY UPDATE password = VALUES(password), is_active = 1;

-- A school for the school_admin to administer. Both code and email are UNIQUE,
-- so guard on both — otherwise re-running after a school was created through the
-- API fails on schools_email_unique instead of being a no-op.
INSERT INTO schools (name, code, email, phone, address, is_active, created_at, updated_at)
SELECT 'Springfield Dev School', 'SPR-DEV', 'dev-office@springfield.test',
       '+91-9876543210', '12 Main Road, Springfield', 1, NOW(), NOW()
WHERE NOT EXISTS (
    SELECT 1 FROM schools
    WHERE code = 'SPR-DEV' OR email = 'dev-office@springfield.test');

-- Link: this is what TenantResolver reads to derive the school for the request.
INSERT INTO school_admins (user_id, school_id, phone, created_at, updated_at)
SELECT u.id, s.id, '+91-9876543210', NOW(), NOW()
FROM users u, schools s
WHERE u.email = 'dev-school@schoolsaavy.test' AND s.code = 'SPR-DEV'
  AND NOT EXISTS (SELECT 1 FROM school_admins sa WHERE sa.user_id = u.id);
