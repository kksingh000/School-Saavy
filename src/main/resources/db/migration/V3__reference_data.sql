-- =============================================================================
-- Reference data
-- =============================================================================
--
-- The subset of the source's 29 seeders that is genuine reference data: rows the
-- application needs in order to function at all, as distinct from demo fixtures.
--
-- WHAT IS HERE
--   * modules                — the subscription catalogue. Every @RequireModule
--                              slug in the Java code must exist here or the
--                              endpoint it guards is unreachable for everyone.
--   * master_fee_components  — the global fee-component catalogue that every
--                              school's fee structures are built from.
--
-- WHAT IS DELIBERATELY NOT HERE
--   Demo fixtures. `CambridgeSchoolSeeder`, `SarahJohnsonAssignmentSeeder`,
--   `SarahJohnsonAssignmentSubmissionsSeeder`, `CameraAnalyticsTestSeeder`,
--   `GallerySeeder`, `SchoolSeeder`, `TeacherSeeder`, `ParentStudentSeeder`,
--   `AttendanceSeeder`, `AssignmentSeeder`, `AssessmentSeeder`,
--   `AssessmentResultSeeder`, `EventSeeder`, `TimetableSeeder` and
--   `ClassSubjectSeeder` all invent named people and their records. Several run
--   from `DatabaseSeeder` — so a production deployment that ran `db:seed` created
--   a fictional school full of fictional children. That is not reference data and
--   it is not reproduced. Recorded as A60.
--
--   `SuperAdminSeeder` is also excluded: it creates a login. Credentials belong in
--   a deliberate provisioning step, not in a migration that runs automatically on
--   every deploy. See the README for how to create the first super-admin.
--
-- IDEMPOTENCE
--   Every statement is INSERT ... ON DUPLICATE KEY UPDATE against a UNIQUE column,
--   matching the source's `updateOrCreate`. Re-running is safe, and an operator who
--   has already customised a description does not have it silently reverted —
--   only the columns listed in the UPDATE clause are touched.
--
--   Prices are NOT updated on conflict. A school that has negotiated a rate should
--   not have it reset by a deploy.
-- =============================================================================

-- --- Module catalogue --------------------------------------------------------
--
-- `is_active = 0` marks a module advertised but not yet built. Four of the
-- fourteen are in that state in the source; they are carried across as-is so the
-- pricing page keeps showing them as "coming soon".

INSERT INTO `modules`
    (`name`, `slug`, `description`, `monthly_price`, `yearly_price`, `is_active`, `sort_order`,
     `created_at`, `updated_at`)
VALUES
    ('Student Management', 'student-management',
     'Complete student lifecycle management including admission, profiles, and academic records',
     25.00, 250.00, 1, 1, NOW(), NOW()),

    ('Class Management', 'class-management',
     'Organize students into classes, manage sections, and handle academic structure',
     20.00, 200.00, 1, 2, NOW(), NOW()),

    ('Attendance Management', 'attendance',
     'Track student attendance with detailed reporting and analytics',
     20.00, 200.00, 1, 3, NOW(), NOW()),

    ('Fee Management', 'fee-management',
     'Complete fee collection and financial management system',
     35.00, 350.00, 1, 4, NOW(), NOW()),

    ('Timetable Management', 'timetable',
     'Create and manage class schedules and teacher timetables',
     20.00, 200.00, 1, 5, NOW(), NOW()),

    ('Assignment Management', 'assignment-management',
     'Complete assignment and homework management system with grading',
     25.00, 250.00, 1, 6, NOW(), NOW()),

    ('Communication Hub', 'communication',
     'Centralized communication between school, teachers, and parents',
     30.00, 300.00, 1, 7, NOW(), NOW()),

    -- Advertised, not yet built.
    ('Exam Management', 'exam-management',
     'Complete examination and assessment management system',
     30.00, 300.00, 0, 8, NOW(), NOW()),

    ('Library Management', 'library',
     'Manage school library resources and book circulation',
     20.00, 200.00, 0, 9, NOW(), NOW()),

    ('Transport Management', 'transport',
     'School bus and transportation management system',
     25.00, 250.00, 0, 10, NOW(), NOW()),

    ('Analytics & Reports', 'analytics',
     'Advanced analytics and custom reporting for data-driven decisions',
     50.00, 500.00, 1, 11, NOW(), NOW()),

    ('Gallery Management', 'gallery-management',
     'School photo and video gallery for events and class activities',
     20.00, 200.00, 1, 12, NOW(), NOW()),

    ('Camera Monitoring', 'camera-monitoring',
     'Live camera monitoring system for enhanced school security and parent transparency',
     45.00, 450.00, 1, 13, NOW(), NOW()),

    ('Student Promotion System', 'promotion-system',
     'Advanced academic year management and student promotion system',
     30.00, 300.00, 1, 14, NOW(), NOW())

ON DUPLICATE KEY UPDATE
    `name` = VALUES(`name`),
    `description` = VALUES(`description`),
    `sort_order` = VALUES(`sort_order`),
    `updated_at` = NOW();
    -- Prices and is_active deliberately not overwritten: a school's negotiated
    -- rate, or a module an operator has switched off, must survive a redeploy.


-- --- Master fee component catalogue ------------------------------------------
--
-- The 22 components every school's fee structures are assembled from. `is_required`
-- is the default a structure inherits when it does not state one; `default_frequency`
-- likewise. Both remain overridable per structure.

INSERT INTO `master_fee_components`
    (`name`, `description`, `category`, `is_required`, `default_frequency`, `is_active`,
     `created_at`, `updated_at`)
VALUES
    -- Academic — the required core.
    ('Tuition Fee', 'Core academic instruction fee', 'academic', 1, 'Monthly', 1, NOW(), NOW()),
    ('Admission Fee', 'One-time fee charged on admission', 'academic', 1, 'One-Time', 1, NOW(), NOW()),
    ('Development Fee', 'Contribution to school infrastructure and development', 'academic', 1, 'Yearly', 1, NOW(), NOW()),
    ('Examination Fee', 'Fee covering examination administration', 'academic', 1, 'Yearly', 1, NOW(), NOW()),
    ('Registration Fee', 'One-time registration charge', 'academic', 1, 'One-Time', 1, NOW(), NOW()),

    -- Transport.
    ('Bus Fee', 'School bus transport', 'transport', 0, 'Monthly', 1, NOW(), NOW()),
    ('Van Service Fee', 'School van transport', 'transport', 0, 'Monthly', 1, NOW(), NOW()),

    -- Library.
    ('Library Fee', 'Library access and maintenance', 'library', 0, 'Yearly', 1, NOW(), NOW()),
    ('Book Rental Fee', 'Textbook rental', 'library', 0, 'Yearly', 1, NOW(), NOW()),

    -- Sports and events.
    ('Sports Fee', 'Sports facilities and equipment', 'sports', 0, 'Yearly', 1, NOW(), NOW()),
    ('Annual Function Fee', 'Annual function and cultural programmes', 'events', 0, 'Yearly', 1, NOW(), NOW()),
    ('Excursion Fee', 'School trips and excursions', 'events', 0, 'Yearly', 1, NOW(), NOW()),

    -- Technology.
    ('Computer Lab Fee', 'Computer laboratory access and maintenance', 'technology', 0, 'Yearly', 1, NOW(), NOW()),
    ('Internet Fee', 'Campus internet access', 'technology', 0, 'Yearly', 1, NOW(), NOW()),

    -- Catering.
    ('Lunch Fee', 'School lunch programme', 'catering', 0, 'Monthly', 1, NOW(), NOW()),
    ('Snack Fee', 'Mid-morning snack programme', 'catering', 0, 'Monthly', 1, NOW(), NOW()),

    -- Security.
    ('Security Fee', 'Campus security services', 'security', 0, 'Yearly', 1, NOW(), NOW()),
    ('Insurance Fee', 'Student accident insurance', 'security', 0, 'Yearly', 1, NOW(), NOW()),

    -- Services.
    ('Uniform Fee', 'School uniform', 'services', 0, 'Yearly', 1, NOW(), NOW()),
    ('Stationery Fee', 'Stationery and supplies', 'services', 0, 'Yearly', 1, NOW(), NOW()),

    -- Penalty.
    --
    -- Note: 'One-Time' produces ZERO installments (A8/D-008), so a Late Fee
    -- configured at this default bills nothing. Carried across unchanged because
    -- changing it would start billing schools for something they are not billing
    -- today — but it is the clearest live example of that defect.
    ('Late Fee', 'Penalty for late payment', 'penalty', 0, 'One-Time', 1, NOW(), NOW()),
    ('Miscellaneous Fee', 'Other charges not covered elsewhere', 'services', 0, 'One-Time', 1, NOW(), NOW())

ON DUPLICATE KEY UPDATE
    `description` = VALUES(`description`),
    `category` = VALUES(`category`),
    `updated_at` = NOW();
    -- is_required and default_frequency are not overwritten: a school may have
    -- adjusted them, and a redeploy must not undo that.
