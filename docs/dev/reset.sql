-- =============================================================================
-- Local development reset — wipes the data the smoke test creates.
-- =============================================================================
-- smoke-test.sh creates a new school and class on every run (the codes carry a
-- random suffix so repeated runs do not collide), and every login mints a token,
-- so these tables grow each time. This clears them without touching the schema.
--
--   mysql -u root -p schoolsaavy < docs/dev/reset.sql
--
-- Re-run docs/dev/seed-admin.sql afterwards to get the two accounts back.
-- Never point this at anything but a local database.
-- =============================================================================

SET FOREIGN_KEY_CHECKS = 0;

TRUNCATE TABLE personal_access_tokens;
TRUNCATE TABLE classes;
TRUNCATE TABLE academic_years;
TRUNCATE TABLE school_admins;
TRUNCATE TABLE schools;
TRUNCATE TABLE users;

SET FOREIGN_KEY_CHECKS = 1;
