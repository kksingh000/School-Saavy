# Migration Matrix

Phase 11 tracking. Every feature of the PHP application appears here with exactly one status.

| Status | Meaning |
|---|---|
| ✅ **MIGRATED** | Implemented, compiles, tested, behaviour verified against the PHP source |
| 🟨 **IN PROGRESS** | Partially implemented |
| ⬜ **PENDING** | Not started |
| 🚫 **REMOVED** | Intentionally not migrated — justification required |
| ⚠️ **BLOCKED** | Needs information or a decision |

**Last updated:** 2026-08-18 · **Modules complete:** 6 of 10 (0–5) · **Endpoints migrated:** 185 of ~380 · **Tests:** 282 passing

---

## Module 0 — Foundation ✅

| Feature | PHP source | Spring implementation | Status | Verified by |
|---|---|---|---|---|
| Build & dependency graph | `composer.json` | `pom.xml`, `mvnw` | ✅ | `mvnw test` green |
| Environment config | `.env`, `config/*.php` | `application.yml` + `@ConfigurationProperties` | ✅ | Binding on startup |
| DB schema (50 tables) | 92 migrations | `V1__baseline_laravel_schema.sql` | ✅ | Hand-verified vs. migrations |
| Runtime tables | Laravel `jobs` table | `V2__spring_runtime_tables.sql` | ✅ | Additive only |
| Pagination contract | `LengthAwarePaginator` | `LaravelPage<T>` | ✅ | 16 contract tests |
| Response envelope B | `{status,data,message}` | `ApiResponse<T>` | ✅ | Compile + shape review |
| Response envelope C | `{success,message}` | `SimpleResponse<T>` | ✅ | Compile + shape review |
| Error contract | `Handler.php` + inline catches | `GlobalExceptionHandler` | ✅ | Shape review vs. source |
| Tenancy | `InjectSchoolData` middleware | `TenantContext` | ✅ | See D-004 |
| Timestamp format | Carbon `toJSON()` | `JacksonConfig` | ✅ | Format pinned to `.SSSSSS'Z'` |
| Soft deletes | `SoftDeletes` trait | `SoftDeletableEntity` | ✅ | Base class |
| CORS | `config/cors.php` | `WebConfig` | ✅ | Compile |

**Not yet exercised against a database.** Hibernate's `validate` against V1, and the
Flyway baseline itself, are verified in Module 1 when the first entities land — locally
this needs a MySQL instance, in CI it runs under Testcontainers (see D-020).

---

## Module 1 — Identity & Auth ✅ code-complete (13 endpoints)

> Entity mapping is deliberately **demand-driven**: the 11 tables the auth and profile
> paths touch are mapped; the other ~40 land with the module that uses them. Mapping all
> 51 up front would produce a large body of code that nothing exercises and nothing
> verifies.


| Feature | PHP source | Status | Verified by |
|---|---|---|---|
| Identity entities (User, School, SchoolAdmin, SuperAdmin, Teacher, ParentProfile, Student, ParentStudent, PersonalAccessToken, PasswordResetToken, AcademicYear) | 11 Eloquent models | ✅ | Compiles; schema-matched by hand |
| Identity repositories (10) | Eloquent + query scopes | ✅ | Compiles |
| Sanctum token service (`{id}\|{secret}`, SHA-256, constant-time compare) | Sanctum | ✅ | 20 unit tests |
| bcrypt `$2y$` verification — **no password resets needed** | `Hash::check` | ✅ | 6 unit tests (D-002) |
| Token expiry derived from `created_at` | `checkToken` | ✅ | 5 unit tests (A14 / D-003) |
| `SanctumAuthenticationFilter` (replaces `auth:sanctum`) | middleware | ✅ | Compiles; needs DB test |
| `TenantResolver` + `TenantContext` (replaces `InjectSchoolData`) | middleware | ✅ | Compiles; needs DB test (D-004, D-024) |
| `SecurityConfig` — public/authenticated route map | route groups | ✅ | Compiles; needs DB test |
| `POST /api/auth/login` (email + password + **user_type**) | `AuthController::login` | ✅ | Compiles; needs DB test |
| `POST /api/auth/logout` | `AuthController::logout` | ✅ | Compiles; needs DB test |
| `GET /api/auth/me` | `AuthController::me` | ✅ | Compiles; needs DB test |
| `POST /api/auth/refresh` (accepts expired tokens) | `AuthController::refresh` | ✅ | Compiles; needs DB test |
| `GET /api/auth/check` | `AuthController::checkToken` | ✅ | Compiles; needs DB test |
| Parent children join (native SQL) | `ParentService::getParentChildren` | ✅ | Compiles; needs DB test (D-023) |
| `UserResource` + 5 profile resources | `*Resource` classes | ✅ | Compiles; needs shape test |
| `POST /api/auth/password/send-otp` | `PasswordResetController::sendResetOtp` | ✅ | 6 unit tests (D-021) |
| `POST /api/auth/password/verify-otp` | `PasswordResetController::verifyOtp` | ✅ | 4 unit tests |
| `POST /api/auth/password/reset` | `PasswordResetController::resetPassword` | ✅ | 7 unit tests |
| OTP email (Blade → Thymeleaf) | `PasswordResetOtpMail` + blade | ✅ | Template ported literally |
| `GET /api/profile` | `ProfileController::show` | ✅ | Compiles; needs DB test |
| `PUT /api/profile` | `ProfileController::update` | ✅ | Compiles; needs DB test |
| `POST /api/profile/photo` | `ProfileController::uploadPhoto` | ✅ | Compiles; needs DB test |
| `PUT /api/profile/password` | `ProfileController::changePassword` | ✅ | Compiles; needs DB test |
| `GET /api/profile/statistics` | `ProfileController::getStatistics` | ✅ | Compiles; needs DB test |
| `school.status` → 403 `SCHOOL_DEACTIVATED` | `CheckSchoolStatus` | ✅ | `SchoolStatusInterceptor`; needs DB test |
| Role guard expressions | `CheckUserType`, `CheckSuperAdmin` | ✅ | `Roles` constants (D-005) |
| Rate limiting on login / OTP | *(none in source)* | ✅ | 6 unit tests (D-012) |
| Local file storage (profile photos) | `Storage::disk('public')` | ✅ | Compiles; S3 driver in Module 8 |
| Remaining JPA entities | 51 Eloquent models | ✅ | All **53** entities mapped across Modules 1-9. Table and column names cross-checked against the baseline SQL by `EntitySchemaConsistencyTest` — names only, not types (**D-077**) |

> **Caveat on the ✅ rows above:** "Verified by: compiles; needs DB test" means the code
> is written and type-checks, but has **not** been executed against a database. Hibernate
> schema validation against the Flyway baseline, and the endpoints' actual responses, are
> unverified until a MySQL instance (or Docker for Testcontainers) is available — see **D-020**.

## Module 2 — Platform & Tenancy ✅ code-complete (33 endpoints)

| Feature | PHP source | Status | Verified by |
|---|---|---|---|
| `Module` + `SchoolModule` entities | `Module`, pivot `school_modules` | ✅ | Compiles |
| `SchoolSetting` entity | `SchoolSetting` | ✅ | Compiles |
| `ActivityLog` entity | `ActivityLog` | ✅ | Compiles |
| **PHP value-cast emulation** for settings | `getValueAttribute`/`setValueAttribute` | ✅ | **34 unit tests** |
| Module access check (`checkModuleAccess`) | `BaseController` | ✅ | Compiles; needs DB test |
| `track.activity` → `ActivityTrackingInterceptor` | `TrackActivity` | ✅ | 17 unit tests |
| `ActivityLogger` (async, `REQUIRES_NEW`, fail-safe) | `ActivityLogger` | ✅ | Compiles; needs DB test |
| Repositories (module, school-module, setting, activity-log) | Eloquent scopes | ✅ | Compiles |
| `ModuleController` — 7 endpoints | `ModuleController` | ✅ | Compiles; needs DB test |
| `SchoolSettingController` — 7 endpoints | `SchoolSettingController` | ✅ | Compiles; needs DB test |
| `api.cache` response cache + **working** tag invalidation | `ApiCacheMiddleware` | ✅ | 8 unit tests (fixes A7 / **D-007**) |
| `AdminMenuController` — 13 endpoints (string-PK tree) | `AdminMenuController` | ✅ | 11 unit tests |
| `ActivityLogController` — 5 endpoints | `ActivityLogController` | ✅ | Compiles; needs DB test |
| `/api/health` | closure in `api.php` | ✅ | Compiles; needs DB test |

## Module 3 — Academics Core ✅ code-complete (56 endpoints)

| Feature | PHP source | Status | Verified by |
|---|---|---|---|
| `AcademicYearController` — 11 endpoints | `AcademicYearController` | ✅ | 27 unit tests |
| Year lifecycle (set-current, start-promotion, complete) | `AcademicYearService` | ✅ | 11 unit tests |
| Next-year label arithmetic + display-name default | model helpers | ✅ | 12 unit tests |
| Promotion-window predicates | `isPromotionPeriod`, `canStartPromotion` | ✅ | 15 unit tests |
| `ClassController` — 16 endpoints | `ClassController` | ✅ | Compiles; needs DB test |
| `SubjectController` — 7 endpoints | `SubjectController` | ✅ | Compiles; needs DB test |
| Enrollment (`class_student`), roll-number assignment | `ClassService` | ✅ | Compiles; needs DB test (**A19**) |
| Subject assignment to classes | `ClassService::assignSubjects` | ✅ | Compiles; needs DB test |
| `AdmissionNumberController` — 6 endpoints | `AdmissionNumberController` | ✅ | 20 unit tests |
| `RollNumberController` — 5 endpoints | `RollNumberController` | ✅ | Compiles; needs DB test |
| `TimetableController` — 11 endpoints (incl. bulk ops) | `TimetableController` | ✅ | Compiles; needs DB test |
| Timetable conflict detection (teacher + class) | `validateScheduleConflicts` | ✅ | 13 unit tests, incl. a 10k-case equivalence grid |
| Entities: ClassRoom, Subject, ClassStudent, ClassSubject | 4 models | ✅ | Compiles |
| Repositories: class, subject, enrollment, class-subject | Eloquent scopes | ✅ | Compiles |
| Entities: ClassSchedule, Weekday | `ClassSchedule` | ✅ | Compiles |

## Module 4 — Attendance ✅ code-complete (15 endpoints)

| Feature | PHP source | Status | Verified by |
|---|---|---|---|
| `Attendance` entity + `AttendanceStatus` enum (incl. `leave`) | `Attendance` | ✅ | 22 unit tests |
| `POST /api/attendance` — mark one student | `markSingleAttendance` | ✅ | Compiles; needs DB test |
| `POST /api/attendance/bulk` — mark a class | `markBulkAttendance` | ✅ | Compiles; needs DB test |
| `GET /class/{id}/date` — daily register + summary | `getClassAttendanceByDate` | ✅ | Compiles; needs DB test |
| `GET /class/{id}/report` — range, grouped by date/status | `getClassAttendanceReport` | ✅ | Compiles; needs DB test |
| `GET /student/{id}/report` — range + percentage | `getStudentAttendanceReport` | ✅ | Compiles; needs DB test |
| `/api/teacher/attendance/*` — 4 mirrored routes | `routes/teacher.php` | ✅ | Role-guarded (**D-005**) |
| Domain events (absent, late, low-attendance, consecutive) | `App\Events\Attendance\*` | ✅ | Published; listeners in Module 7 |
| Events fire **after commit** | `DB::commit()` then `event()` | ✅ | `@TransactionalEventListener(AFTER_COMMIT)` |
| Weekly low-attendance sweep | `attendance:check-low` | ✅ | `@Scheduled` + `@SchedulerLock` |
| `withoutOverlapping()` → distributed lock | Laravel cache lock | ✅ | `SchedulingConfig` (Redis) |
| Attendance percentage rule | shared by promotion engine | ✅ | 9 unit tests |

## Module 5 — Assignments & Assessments ✅ code-complete (68 endpoints)

| Feature | PHP source | Status | Verified by |
|---|---|---|---|
| `Assignment` + `AssignmentSubmission` entities | 2 models | ✅ | Compiles |
| Enums: type, assignment status, submission status | 3 ENUM columns | ✅ | Compiles |
| Repositories (assignment, submission) | Eloquent scopes | ✅ | Compiles |
| **Grading rules** (bounds, feedback-only, gradable states) | `gradeSubmission` inline | ✅ | **21 unit tests** (**D-031**, **D-032**) |
| Late-submission + deadline logic | `dueAt`, `isOverdue` | ✅ | Compiles; needs tests |
| `AssignmentController` — 14 endpoints | `AssignmentController` | ✅ | Compiles; needs DB test |
| Submission endpoints + `/api/teacher/assignments/*` mirror | `AssignmentController` | ✅ | Compiles; needs DB test (**D-005**) |
| `AssessmentTypeController` — 8 endpoints | `AssessmentTypeController` | ✅ | Compiles; needs DB test |
| `AssessmentController` — 17 endpoints | `AssessmentController` | ✅ | Compiles; needs DB test |
| `AssessmentResultController` — 6 endpoints | `AssessmentResultController` | ✅ | Compiles; needs DB test |
| `/api/teacher/assessments/*` — 7 endpoints | `routes/teacher.php` | ✅ | Role-guarded (**D-005**) |
| Assessment status machine + pass/fail + percentage | model helpers | ✅ | **31 unit tests** |
| Performance analytics (`StudentPerformanceController`) | `StudentPerformanceController` | ✅ | Delivered in Module 9 (**A58**, **D-069**) |
| 5-minute assessment status scheduler | `assessment:update-status` | ✅ | `@Scheduled` + `@SchedulerLock`; 7 tests |

## Module 6 — Fees ✅ code-complete (17 endpoints + 5 scheduled sweeps)

The highest-risk module: it carries the money defects. Both money calculations were
built and tested as **pure functions before being wired to persistence**, so the
arithmetic is verified independently of the database that is not available here.

| Feature | PHP source | Status | Verified by |
|---|---|---|---|
| 8 entities (`MasterFeeComponent` → `PaymentAllocation`) | 8 models | ✅ | Compiles |
| 4 enums (frequency, installment/payment status, method) | ENUM columns | ✅ | Compiles |
| 8 repositories | Eloquent scopes | ✅ | Compiles |
| **Installment schedule generation** | `GenerateStudentFeeInstallments` | ✅ | **22 unit tests** (**D-008**, **D-009**) |
| **Payment allocation arithmetic** | `AllocatePayment` | ✅ | **12 unit tests** incl. conservation invariant |
| Atomic + locked + idempotent allocation | — (absent in source) | ✅ | **D-006 / D-036** |
| Synchronous installment generation + regeneration guard | queued w/ 5s delay | ✅ | **D-037** |
| `FeeManagementController` — 17 endpoints | `FeeManagementController` | ✅ | Compiles; needs DB test |
| Consolidated dues view | `ConsolidatedStudentDueResource` | ✅ | Compiles (**D-033** fixes `overdue_days`) |
| Module subscription gate | `checkModuleAccess` ×17 | ✅ | **9 unit tests** (**D-035**) |
| 5 scheduled sweeps (due 0/1/3 d, overdue, due-tomorrow) | 5 `Schedule::command` | ✅ | **11 unit tests** |
| **Overdue status transition** | — (absent in source) | ✅ | **D-034** — fixes A27 |
| Receipt PDF | — | N/A | **Not a feature.** `barryvdh/laravel-dompdf` is declared in `composer.json` but referenced by no code in `app/` or `routes/`. Nothing to migrate; the dependency is simply unused (**A29**). |
| **Fee notification listeners** | `FeeManagement` listeners + 4 jobs | ✅ | AFTER_COMMIT + async (**D-072**) |

## Module 7 — Communications ✅ code-complete (36 endpoints + 1 scheduled sweep)

| Feature | PHP source | Status | Verified by |
|---|---|---|---|
| 6 entities (notification, delivery, device token, event, acknowledgment, contact) | 6 models | ✅ | Compiles |
| 10 enums (type, target, priority ×2, status ×2, delivery, recurrence, contact ×2) | ENUM columns + constants | ✅ | Compiles |
| 6 repositories | Eloquent scopes | ✅ | Compiles |
| **Audience resolution** (10 target types, school-scoped, de-duplicated) | `getRecipients` + 4 private methods | ✅ | **12 unit tests** (**A32**, **A34**, **D-039/040**) |
| **FCM v1 payload** | `FirebaseService::buildMessage` | ✅ | **13 unit tests** |
| Firebase client (send, error interpretation, token retirement) | `FirebaseService` | ✅ | Compiles (**D-042**, **D-046**) |
| Delivery tracking + retry of failed only | `ProcessNotificationDelivery` | ✅ | Compiles (**D-041**) |
| `NotificationController` — 11 endpoints | `NotificationController` | ✅ | Compiles; needs DB test (**A38** fixed by construction) |
| Parent inbox — 5 endpoints | `routes/parent.php` | ✅ | Role-guarded |
| Device tokens — 3 endpoints (both path prefixes) | 2 endpoints ×2 prefixes | ✅ | Compiles |
| **Scheduled notification dispatch** | machinery exists, never triggered | ✅ | **D-043** — ⚠️ cutover risk |
| `EventController` — 14 endpoints | `EventController` | ✅ | Compiles; needs DB test |
| **Recurrence expansion** (capped) | `generateRecurringEvents` | ✅ | **16 unit tests** (**A30**, **D-044**) |
| **Contact spam scoring** | `calculateSecurityScore` | ✅ | **20 unit tests** (**A31**) |
| Contact form + admin queue — 5 endpoints | `ContactController` | ✅ | Compiles (**D-045**) |
| Module gate on events (`communication`) | `checkModuleAccess` ×14 | ✅ | **D-035** |
| **Contact mailables** (2; OTP done in Module 1) | `AppMail` | ✅ | Recipients configurable (**A62**, **D-073**) |
| **Attendance notification listeners** | `Attendance` listeners + 4 jobs | ✅ | 17 jobs collapse to 1 composer (**A61**, **D-072**) |
## Module 8 — Media & Monitoring ✅ code-complete (30 endpoints + 2 scheduled sweeps)

The module carrying the privacy-sensitive surfaces: live video of children, and photos of
them. The access decision is a pure, exhaustively tested function rather than inline
service logic.

| Feature | PHP source | Status | Verified by |
|---|---|---|---|
| 6 entities (album, media, camera, permission, access log, schedule) | 6 models | ✅ | Compiles |
| 10 enums | ENUM columns | ✅ | Compiles |
| 6 repositories | Eloquent scopes | ✅ | Compiles |
| **Camera access decision** | `canParentAccessCamera` | ✅ | **22 unit tests** (**A39**, **A40**, **D-047**) |
| **Scoped stream tokens** (HMAC, 5-min) | raw API token in URL | ✅ | **14 unit tests** (**A43**, **D-048**) |
| **Upload storage + hardening** | `Storage` facade | ✅ | **22 unit tests** (**D-050**) |
| Access audit logging (grants *and* denials) | partial | ✅ | Compiles |
| `CameraController` — 6 endpoints | 15 endpoints | 🔶 | CRUD + permissions done; analytics/stream-management pending |
| `ParentCameraController` — 3 endpoints | 4 endpoints | ✅ | Compiles; needs DB test |
| `GalleryController` — 7 endpoints | 11 endpoints | 🔶 | Albums + media done; classes/events/filter-options/stats pending |
| `ParentGalleryController` — 2 endpoints | 2 endpoints | ✅ | Compiles; needs DB test |
| **Abandoned session sweep** | — (absent) | ✅ | **D-049** — fixes A41 |
| **Permission expiry sweep** | — (absent) | ✅ | **D-049** — fixes A42 |
| Camera schedules (entity + repo only) | `CameraSchedule` | 🔶 | No endpoints in source routes; entity mapped |
| **Thumbnail generation** | `ThumbnailService` | ✅ | **20 unit tests** on real image bytes (**D-074**) |
| **Media-server status polling** | `MediaServerService` | ✅ | Optional, 10s cache; fixes a false `is_live` (**D-075**) |
| **Camera analytics** — 2 endpoints | `getAnalytics`, `getSystemAnalytics` | ✅ | Denial counts surfaced |
## Module 9 — Promotion, Import, Dashboards, Super-Admin ✅ code-complete (53 endpoints)

| Feature | PHP source | Status | Verified by |
|---|---|---|---|
| 4 promotion entities + 3 enums | 4 models | ✅ | Compiles |
| 4 promotion repositories + performance query | Eloquent + in-PHP loops | ✅ | Compiles (**D-052**) |
| **Promotion decision** (thresholds, weighting, grace) | `PromotionCriteria::evaluateStudent` | ✅ | **20 unit tests** (**A44**, **D-051**) |
| Destination resolution (3-step precedence) | scattered across service | ✅ | Compiles (**A48**, **A51**, **D-053**) |
| Single-student evaluation | `evaluateStudent` | ✅ | Compiles; needs DB test |
| Manual override (reason required, never reverted) | `overrideDecision` | ✅ | Compiles (**A52**, **D-054**) |
| Promotion statistics + listings | `getStatistics`, `getStudentPromotions` | ✅ | Compiles; `@ApiCache` matches source TTLs |
| `PromotionController` — 15 endpoints | 11 endpoints | ✅ | All source endpoints, plus criteria detail/deactivate |
| **Promotion criteria CRUD + validation** | `storeCriteria`, `getCriteria` | ✅ | **12 unit tests** (**A44**, **D-065**) |
| Readiness pre-flight check (7 checks) | `getPromotionReadiness` | ✅ | Compiles; needs DB test |
| **Data consistency — all 4 checks** | `checkDataConsistency` (1 of 4) | ✅ | **A56**, **D-064** |
| Batch evaluation + progress tracking | `bulkEvaluate`, `getBatchProgress` | ✅ | Synchronous, live counters (**A49**, **D-058**) |
| **Applying promotions to enrolments** | `applyPromotions` | ✅ | Non-destructive; per-student transactions (**A53**, **D-056/057**) |
| **Student CSV import — row parsing** | `StudentImportService` | ✅ | **25 unit tests** (**A54**, **D-059**) |
| **CSV parsing** (BOM, CRLF, quoting, ragged rows) | inline in service | ✅ | **17 unit tests** (**D-060**) |
| 2 import entities + enum + 2 repositories | 2 models | ✅ | Compiles |
| Import run — per-row transactions, live counters | `ProcessStudentImport` | ✅ | Compiles (**D-061**) |
| `StudentImportController` — 7 endpoints | 7 endpoints | ✅ | Compiles; needs DB test |
| **Parent account creation from import** | `StudentImportService` | ✅ | No credential minted; reset-flow entry (**A55**, **D-067**) |
| **Dashboard analytics** — 7 endpoints | `DashboardController` (6) | ✅ | Aggregate queries (**A57**, **D-068**) |
| **`StudentPerformanceController`** — 3 endpoints | 3 endpoints | ✅ | Tenant-scoped (**A58**, **D-069**) |
| **Super-admin school management** — 11 endpoints | `SuperAdminSchoolController` | ✅ | Cross-tenant, class-level guard (**A59**, **D-071**) |
| **Platform analytics** — 7 endpoints | `SuperAdminAnalyticsController` | ✅ | Cross-tenant aggregates (**D-071**) |
| **Reference data** (modules, fee components) | 2 of 29 seeders | ✅ | `V3__reference_data.sql`, idempotent (**D-070**) |
| 14 demo-fixture seeders | `CambridgeSchoolSeeder` etc. | 🚫 | **Deliberately not ported** (**A60**, **D-070**) |
| `SuperAdminSeeder` (creates a login) | `SuperAdminSeeder` | 🚫 | Credentials belong in provisioning, not a migration (**D-070**) |
---

## 🚫 Intentionally removed

| Feature | Reason | Ref |
|---|---|---|
| `routes/super-admin.php` — 6 endpoints | Never `require`d by `api.php`; unreachable in the source | A2, **D-010** |
| `FeePaymentController` endpoints | Routes commented out at `routes/admin.php:459–504`; tables mapped read-only | A3, **D-011** |
| `FeeManagementController.php.new`, `FeeManagementService.php.new` | Not autoloaded (`.new` extension) | A4 |
| `unit_test_results` endpoints | Superseded by `assessment_results`; no code references it | A5, **D-011** |
| Student-facing endpoints | `students` has no `user_id`; the role cannot authenticate | A13, **D-018** |
| `InjectSchoolData` per-request ERROR log | Log noise, not behaviour | **D-019** |
| Laravel `sessions` table / session auth | Unused by the API | — |
| `/api/contact/debug` echo endpoint | Reflects request headers and IP; debug scaffolding | — |

---

## ⚠️ Open items

| Item | Needs | Ref |
|---|---|---|
| Installment rounding drift (12 × `10000/12` = `9999.96`) | Decision: preserve, or add remainder-on-last-installment | A9, **D-009** |
| Parent's children list includes **soft-deleted students** | Decision: preserve, or filter `deleted_at IS NULL` (children would disappear from parents' apps) | A17, **D-023** |
| `school.subscription_plan` is a permanently-null field in the login response | Decision: drop the key, or add the column and implement it | A16, **D-022** |
| Third occurrence of the retired `admin` role literal | Grep the PHP codebase for `'admin'` string comparisons before cutover — A1, A15 share this root cause | A15, **D-021** |
| **Module subscriptions never actually expire** | `checkModuleAccess` tests `status = 'active'` only and never compares `expires_at` to today; no scheduled job flips the status. A lapsed subscription keeps working indefinitely. Decision: preserve, or enforce the date (would revoke access for any school past its expiry) | A18 |
| **Roll-number allocation could violate its own unique constraint (A19)** | `getNextRollNumber` takes `max()` over *active* enrolments only, but the unique key `(class_id, roll_number)` covers all rows — so a departed student's number gets reissued and the insert fails. Fixed by taking the max across all enrolments (**D-028**) | A19 |
| **Admission numbers have no sequence counter (A20)** | The next number is derived by loading every existing number for the school and taking `max()+1` — O(students) per call, and racy: two concurrent creates derive the same number and one insert loses to the unique key. A 1000-attempt retry loop is the source's mitigation. A sequence table would fix both but changes the schema and the numbers issued | A20 |
| **`students.admission_number` is globally unique, not per-school** | So one school can block another's number. Same shape as the `subjects.code` issue | A21 |
| **`migrate-existing` renumbers live students** | Not implemented — rewriting identifiers that appear on printed records and in other systems is destructive. The endpoint reports statistics instead (**D-030**) | A22 |
| **Timetable allows room double-booking (A23)** | Conflicts are checked for teacher and class, but never for `room_number` — two classes can be timetabled into the same room at the same time. Preserved; adding the rule would reject timetables schools currently save | A23 |
| **Attendance is one record per student per DAY, not per class (A24)** | The unique key is `(student_id, date)` with no `class_id` — marking a student in a second class on the same date *overwrites* the first record. Makes this a daily register, not a per-period one | A24 |
| **`excused` and `leave` count AGAINST attendance percentage** | Only `present` and `late` count as attended, so an authorised absence still lowers the figure that drives low-attendance alerts and promotion criteria. Preserved; pinned by test | — |
| **Feedback-only grading is unreachable (A25)** | `max_marks` is `NOT NULL DEFAULT 100`, so `requiresNumericalMarks()` is always true and `allowsFeedbackOnlyGrading()` always false. Grading homework by feedback alone is rejected today. Fixed (**D-031**) | A25 |
| **`overdue_days` is a negative fraction (A26)** | Carbon 3 made `diffIn*` signed, so `now()->diffInDays($pastDate)` returns e.g. `-5.234`. Every consolidated-dues response carries a negative, fractional "days overdue". Fixed to a positive whole count (**D-033**) | A26, **D-033** |
| **Installments never become `Overdue` (A27)** | Status is chosen once at generation and never revisited, so rows generated ahead of their due date stay `Pending` forever. `total_overdue_amount` in the dues view is therefore almost always **0** regardless of how late a student is. Fixed with a daily transition sweep; reminder queries widened to match both statuses so notifications keep working (**D-034**) | A27, **D-034** |
| **Two reminder sweeps select the same installments (A28)** | `fees:check-due --days=1` at 17:00 and `fees:check-due-tomorrow` at 18:00 both target tomorrow's due date, differing only in which event they raise — parents get two messages an hour apart. Preserved; pinned by test. Decision: keep both, or retire one | A28 |
| **`dompdf` is declared but never used (A29)** | `barryvdh/laravel-dompdf` is in `composer.json` with no reference anywhere in `app/` or `routes/`. No receipt/PDF feature exists to migrate; the dependency can be dropped from the PHP project | A29 |
| **Cross-tenant leak in class audience queries (A32)** | `getClassParents($schoolId, $classIds)` accepts a school id and never uses it; `getSpecificUsers($ids)` has no school filter and no active check. Works only because class/user ids are globally unique. Fixed — every audience query is school-scoped (**D-040**) | A32, **D-040** |
| **FCM topic methods are dead code (A33)** | `sendToTopic`, `subscribeToTopic`, `unsubscribeFromTopic` and the three `get*Topic()` helpers are called from nowhere. Not ported | A33 |
| **Dual-role users are notified twice (A34)** | `all_school_users` merges parents and teachers with `array_merge`; someone who teaches at the school and has a child there gets two copies and two delivery rows, double-counting the totals. Fixed by de-duplication (**D-040**) | A34, **D-040** |
| **Dead device tokens are never retired (A35)** | Firebase's `UNREGISTERED` response is recorded against the delivery and ignored; the token stays active and fails on every future notification forever. Fixed (**D-042**) | A35, **D-042** |
| **Retry cannot fix a partial send (A36)** | `retryFailedNotification` rejects anything whose status is not exactly `failed`, so a `partial` send — the most common failure mode — has no retry path. Widened to both (**D-039** family) | A36 |
| **Scheduled notifications are never sent (A37)** | The command, job and service method all exist, but `routes/console.php` schedules seven commands and none is a notification command. Unless an external cron runs `notifications:process-scheduled`, scheduled notifications sit unsent. Fixed with an owned cron (**D-043**) — ⚠️ **check for a backlog before cutover** | A37, **D-043** |
| **`GET notifications/stats` returns 500 (A38)** | `routes/admin.php` declares `GET notifications/{id}` (line 370) before `GET notifications/stats` (line 377). Laravel matches in declaration order, so `/stats` reaches `show(int $id)` with the string `"stats"` → `TypeError` → 500. The endpoint has never worked. Spring prefers literal segments over patterns, so the port fixes it by construction | A38 |
| **Contact-form spam score is computed and ignored (A31)** | `calculateSecurityScore` runs on every submission and is stored, but nothing thresholds on it — "Disabled spam filtering". Separately, `ContactSubmission::calculateSpamScore()` implements a *different* rule set with different weights and is called from nowhere. Preserved; only the live scorer is ported, pinned by 20 tests | A31 |
| **`updateStatus` clears notes when none are sent** | `$request->notes` is written unconditionally, so a caller changing only the status nulls the notes. Preserved | — |
| **`camera_permissions` does not gate access (A39)** | `canParentAccessCamera` decides purely on class enrolment; the permission workflow is never consulted, so a `restricted` camera is open to every parent of that class. **Decided: left as source behaviour** — enabling it would cut off live access with no fallback, since the table was likely never populated. `GET /api/cameras/access-enforcement-readiness` now reports whether it is safe to enable (**D-047**, **D-066**) | A39, **D-066** |
| **An unassigned camera is open to every parent (A40)** | `if (!->room_id) return true;`. An entrance or playground camera with no room is viewable by any parent — invisible in the listing but streamable by id. **Decided: closed by default** (`deny-unassigned-cameras` now `true`); such cameras appear in no listing, so closing them affects only a caller that already knew the id (**D-066**) | A40, **D-066** |
| **Abandoned camera sessions are never closed (A41)** | A parent who closes the app without calling `endSession` leaves a row with null `access_end_time` forever, counting as zero seconds in every viewing report. Fixed with a 15-minute sweep (**D-049**) | A41, **D-049** |
| **`request_status = 'expired'` is never written (A42)** | The value is in the ENUM and no code path sets it, so lapsed temporary grants show as live in the admin list. Cosmetic — the access check already refuses out-of-window grants. Fixed with a nightly sweep (**D-049**) | A42, **D-049** |
| **The caller's full API token is put in the stream URL (A43)** | `getStreamingCredentials` embeds the Sanctum bearer token in `rtmp://…?token=…` and caches it 24h. That credential reads fees, attendance, everything — and lands in media-server logs, proxy logs, the response body, and any shared screenshot. Replaced with a scoped 5-minute HMAC token (**D-048**) | A43, **D-048** |
| **`getEstimatedRecipients()` returns a hardcoded 100** | `app/Models/Event.php` — "Replace with actual logic". A placeholder shipping in production; any UI showing an event's reach shows 100 regardless. Not ported | — |
| **Promotion weightings are never validated (A44)** | `validateWeightages()` exists and checks they sum to 100; `evaluateStudent()` never calls it. Weightings of 50/50/50 give a weighted score up to 150 compared against a percentage threshold, and nothing refuses it. Check exposed as `Weightings.sumsTo100()`; both over- and under-summing pinned by tests | A44, **D-055** |
| **Two criteria fields are stored but never evaluated (A46)** | `minimum_attendance_days` and `maximum_disciplinary_actions` are fillable and API-exposed but read by nothing — and there is no disciplinary-actions table for the latter to consult. A school setting either finds it silently ignored. Mapped and documented, not implemented | A46, **D-055** |
| **Three promotion statuses are never written (A45)** | `transferred`, `graduated` and `withdrawn` are in the ENUM; nothing sets them. They describe a student leaving rather than a decision about them | A45 |
| **`overall_score` and `final_percentage` always hold the same value (A47)** | The source writes the weighted score into both columns. Preserved — reports read one or the other | A47 |
| **A class's promotion destination is ambiguous (A48)** | The unique key permits several active mappings from one class and `promotion_order` defaults to `1` on every row, so "the" destination depends on what the database returns first. Made deterministic by ordering on `(promotion_order, id)` | A48, **D-053** |
| **No guard against concurrent promotion batches (A49)** | Two runs over the same academic year write to the same `student_promotions` rows. `hasRunInProgress` supports refusing a second; the source has no equivalent check | A49, **D-054** |
| **A zero-mark assignment poisons the average (A50)** | `calculateAssignmentAverage` skips `max_marks = 0` in the numerator but divides by the unfiltered submission count, dragging every other assignment down. Excluded from both here | A50, **D-052** |
| **A promotion with no destination records as `promoted` (A51)** | When no target class resolves, the source writes `promotion_status = 'promoted'` with a null `to_class_id`. The row cannot be applied, so the student shows as promoted but never moves, and nothing flags it. Recorded `pending` instead | A51, **D-053** |
| **Manual overrides need no reason (A52)** | `overrideDecision` does not require `override_reason`, so a decision about a child's year can be changed by hand with no record of why. Now mandatory; overridden rows are also never reverted by a later automatic run | A52, **D-054** |
| **Three of four consistency checks were never implemented (A56)** | `validateDataConsistency()` declares four issue categories and populates one; the other three return empty arrays untouched. The endpoint reports "no issues" for problems it never looks at, which is worse than not offering the check. All four now implemented (**D-064**) | A56, **D-064** |
| **🔴 Performance endpoints are not tenant-scoped (A58)** | `StudentPerformanceController` opens three handlers with `Student::findOrFail($studentId)` — no school filter. Any authenticated admin can read the attendance, assignment and assessment record of a child at **any other school** by supplying a sequential id. Scoped (**D-069**) | A58, **D-069** |
| **Dashboard counts soft-deleted students (A57)** | `DB::table('students')->count()` ignores `deleted_at`, so a school with withdrawn students shows a headcount higher than it has. Excluded (**D-068**) | A57, **D-068** |
| **A whole super-admin route file is dead (A59)** | `routes/super-admin.php` is required by nothing — only `routes/superadmin.php` is loaded. Its notification stats, Firebase connection test and device-token stats have never been reachable. Not ported | A59, **D-071** |
| **Demo fixtures ship in the production seeder (A60)** | `DatabaseSeeder` runs `CambridgeSchoolSeeder`, `GallerySeeder`, `ParentStudentSeeder` and others that invent named children with attendance records and assignment submissions. A deployment running `db:seed` created a fictional school. Only genuine reference data is ported (**D-070**) | A60, **D-070** |
| **Invalid enum values in notification jobs (A61)** | `SendLateNotificationJob` writes `priority => 'medium'` — not in the `low\|normal\|high\|urgent` ENUM, so MySQL coerces it to `''` or rejects the write. `SendEmergencyAlertJob` writes `type => 'emergency'`, absent from `getTypes()`. Both handled (**D-072**) | A61, **D-072** |
| **A personal Gmail address is hard-coded as a mail recipient (A62)** | `ProcessContactFormSubmission` sends every enquiry to `hello@schoolsaavy.com` and `a-developer-personal-gmail@example.com`, both written into the source. A Rule 6 violation, and enquiries keep reaching an uncontrolled mailbox the day that person leaves. Now configuration with no default (**D-073**) | A62, **D-073** |
| **🔴 Promotion deletes all enrolment history (A53)** | `processPromotion()` calls `$this->student->classes()->detach()` — no arguments — which **deletes every `class_student` row** for that student. Every past class, roll number, enrolment date and note is erased on promotion day. The table has `is_active` and `left_date` for precisely this. Fixed: deactivate and stamp `left_date` (**D-056**) | A53, **D-056** |
| **Import silently creates no parent for some rows (A54)** | `validateParentFields()` checks only the *header row*. A file with both `father_name` and `father_email` columns, where a row fills the name and leaves the email blank, imports the student and creates no parent account — with no error. Now a row-level error (**D-059**) | A54, **D-059** |
| **Promotion application reports success after partial failure** | The job wraps the run in one transaction *and* swallows per-student errors in an inner `catch`. A student that fails is skipped, then the transaction commits — so the run reports success while some students never moved. Now per-student transactions with a report naming failures (**D-057**) | — |
| **The uploaded CSV is stored and never read back (A55-adjacent)** | `student_imports.file_path` keeps the raw file — every imported child's name, date of birth, address and phone, plus parents' contact details — and nothing ever reads it. Not retained here; rejected rows are kept individually instead (**D-062**) | **D-062** |
| **Parent account creation from import is deferred (A55)** | The CSV carries three parent blocks per student and the source creates user accounts from them. Not reproduced: minting accounts with generated credentials is a decision about how those people are told and what they can see about a child, not something a spreadsheet import should settle silently. Blocks are parsed and available; wiring is a small change once the policy is decided (**D-063**) | A55, **D-063** |
| **Reminder commands compare status in the wrong case** | `CheckOverduePaymentsCommand` and `CheckPaymentsDueTomorrowCommand` filter `where('status', 'pending')` while stored values are `'Pending'`. Works only because MySQL's default collation is case-insensitive — it would silently match nothing on a case-sensitive collation | — |
| `school_settings.is_active` is applied inconsistently | `getSetting()` filters on it; the list endpoints do not. A deactivated setting is visible in the UI but reads as absent to code | — |
| Live PHP-vs-Spring response diffing | A running Laravel instance + MySQL; not available on this machine | **D-020** |
| Seed data (29 seeders) | Confirm which are production-relevant vs. demo fixtures (`SarahJohnson*`, `CameraAnalyticsTest*`) | — |
| **Two parallel fee subsystems, one of them dead (A63)** | The schema carries `payments`/`payment_allocations` **and** `fee_payments`/`fee_allocations`, with `Payment`, `PaymentAllocation`, `FeePayment`, `FeeAllocation` and `StudentFee` models for them. Only the first pair is live: every route for `FeePaymentController` and `FeeStructureController` is commented out in `routes/admin.php`, and `StudentFee` targets a `student_fees` table whose migration is commented out too — so that branch cannot execute even if it were routed. It also explains why `payments` has no `receipt_number`: receipts belong to the dead `fee_payments`. Confirmed by tracing routes, not assumed; the live path is `routes/fee-management.php` → `FeeManagementController` → `Payment` + `PaymentAllocation`, which is what was ported. The four dead tables are pinned as deliberately unmapped, with the reason, in `EntitySchemaConsistencyTest` (**D-076**) | A63, **D-076** |
| **The entity count in earlier drafts was wrong** | This document said 87 JPA entities. That figure counted files *mentioning* `@Entity` — imports, javadoc, and `@EntityListeners` on `BaseEntity`, which begins with the same characters. The real count is **53**, now pinned by a test rather than by grep | — |
| **🔴 24 enum fields would have written the wrong values (A64 — a defect in this migration, not the source)** | Modules 7, 8 and 9 mapped their enums with `@Enumerated(EnumType.STRING)`, which stores the Java constant name. The columns hold Laravel's values: `pending`, `Teacher`, `IT Manager` — never `PENDING`, `TEACHER`, `IT_MANAGER`. On the 22 `ENUM` columns MySQL rejects the write in strict mode and stores `''` otherwise; on `notifications.type` and `notifications.target_type`, which are `VARCHAR(255)`, **nothing objects at all** and the rows silently diverge from every PHP-written row beside them. Reads were equally broken: `Enum.valueOf(NotificationStatus, "pending")` throws. Every one of the 24 enums already carried the correct `getValue()`/`fromValue()` — they simply were not wired to a converter, unlike Modules 1–6. Fixed: a nested `@Converter` on each enum, `@Convert` on each field, and `@Enumerated` now banned outright by test (**D-078**) | A64, **D-078** |
| **🔴 The application could not start without Redis (A65 — a defect in this migration)** | Four beans took a hard constructor dependency on Redis: `ApiCacheStore`, `HealthController`, `ContactService`, and the ShedLock `lockProvider`. `schoolsaavy.api-cache.enabled=false` did not help — the flag was checked at *call* time and the bean was *wired* unconditionally. So a deployment that had not provisioned Redis failed at startup with an unsatisfied-dependency error naming a cache bean, and the health endpoint a load balancer would use to diagnose it was itself one of the four that would not start. `SchedulingConfig`'s own comment described the `shedlock` table as "available as a fallback if Redis is ever dropped" — nothing implemented that fallback. Fixed: `ObjectProvider` where the feature degrades (cache reports disabled, health reports `not configured`), a real JDBC lock provider fallback, and fail-closed for the contact form, whose anti-bot token cannot be verified without Redis (**D-082**) | A65, **D-082** |
| **🔴 Two dashboard queries referenced a column that does not exist (A66 — a defect in this migration)** | `DashboardQuery.assignmentsByStatus` and `PerformanceQuery` both filtered on `a.deletedAt is null`, but `assignments` has no `deleted_at` column and `Assignment` does not extend `SoftDeletableEntity`. **Hibernate validates every `@Query` when it builds the `SessionFactory`**, so this did not fail on a dashboard request — it prevented the entire application from starting, in production, on first deploy. Neither the 624 unit tests nor the static schema cross-checks could catch it: the checks verify entity-to-schema agreement, and here the entity and schema agreed with each other while a *query* referenced something neither had. Only booting the context finds this class. Fixed by removing both clauses (**D-083**) | A66, **D-083** |
| **Outbound HTTP clients were built at startup** | `FirebaseMessagingClient` and `MediaServerClient` called `RestClient.Builder.build()` in their constructors, creating connection pools and selector threads for integrations that are disabled by default. Now built on first use, matching the already-lazy `GoogleCredentials` field beside it | A65, **D-082** |
