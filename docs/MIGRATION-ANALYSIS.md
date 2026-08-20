# SchoolSaavy — PHP (Laravel 12) → Spring Boot Migration Analysis

**Source:** `C:\Users\Keshav Singh\Desktop\SchoolSaavy-Backend_updated` (untouched — read-only)
**Target:** `C:\Users\Keshav Singh\Desktop\schoolsaavy-spring` (new, separate project)
**Analysis date:** 2026-08-18
**Status:** Phases 1–8 complete (analysis, inventory, architecture, mapping). Phase 9 (implementation) not started.

---

## 1. What the source system is

| Property | Value |
|---|---|
| Framework | **Laravel 12** (`laravel/framework ^12.0`) |
| Language | PHP 8.2 |
| Shape | **Headless JSON API** — no server-rendered UI except Blade email templates + one PDF receipt template |
| Domain | Multi-tenant school-management SaaS (schools = tenants) |
| Auth | **Laravel Sanctum 4** personal access tokens (bearer) |
| DB | MySQL 8 |
| Cache | Redis (`predis`), also used as a response cache |
| Queue | Database driver (`jobs` table), named queues incl. `fee-processing` |
| Deploy | Docker (php:8.2-fpm), Render; `docker-compose` for local; separate Node.js RTMP media server |

### Size

| Artifact | Count |
|---|---|
| PHP LOC in `app/` | **~52,600** |
| Route declarations | **401** (across 8 route files, ~380 distinct reachable endpoints) |
| Eloquent models | 51 |
| DB tables | ~50 |
| Migrations | 92 |
| Seeders | 29 |
| Controllers | 43 |
| Services | 33 |
| API Resources (serializers) | 35 |
| FormRequests (validators) | 17 |
| Middleware | 11 |
| Queued jobs | 31 |
| Events / Listeners | 16 / 14 |
| Artisan commands | 16 |
| Scheduled tasks | 7 |
| Mailables + Blade templates | 3 + 7 |
| Existing PHPUnit tests | 14 files (thin — mostly Feature smoke tests) |

**This is a large migration.** At Java's typical 1.3–1.8× expansion over Laravel (DTOs, mappers, explicit typing), functional parity is on the order of **70,000–90,000 lines of Java** across ~600 files. It cannot responsibly be done in one shot; the module plan in §9 splits it into 10 shippable increments.

---

## 2. Architecture of the existing system

```
routes/*.php  →  Middleware stack  →  Controller  →  Service  →  Eloquent Model  →  MySQL
                                          ↓             ↓
                                    API Resource    Event → Listener → Job → Firebase FCM
                                    (JSON shape)                    → Mail (SMTP)
```

The codebase is **already layered** (controller → service → model), which maps cleanly onto Spring. Notable deviations that need care:

- Services take `Illuminate\Http\Request` in their constructor and read `school_id` **from the request body/merged attributes**, not from the security principal. This is a request-scoped tenancy hack (see §5).
- `BaseService` provides shared CRUD; several services extend it, several don't.
- Business rules leak into controllers, jobs, listeners, and two closures defined inline in `routes/super-admin.php`.
- Response shapes are **inconsistent across modules** — three different envelope styles coexist (see §6).

---

## 3. Database inventory

~50 tables. Grouped by bounded context. All tenant tables carry `school_id`.

### 3.1 Identity & tenancy
| Table | Notes |
|---|---|
| `users` | `user_type` ENUM(`admin`,`teacher`,`parent`,`school_admin`,`super_admin`), `is_active`, soft deletes. Password = bcrypt. |
| `schools` | tenant root; `code` unique, `is_active`, soft deletes |
| `school_admins`, `super_admins`, `teachers`, `parents`, `students` | profile tables, 1:1 to `users` (except `students`, which has **no** `user_id`) |
| `parent_student` | M:N join + `relationship`, `is_primary` |
| `personal_access_tokens` | Sanctum; `token` = SHA-256 of secret, `tokenable` morph |
| `password_reset_tokens`, `password_resets` | two tables, only one used |
| `sessions`, `cache`, `cache_locks`, `jobs`, `job_batches`, `failed_jobs` | framework infrastructure |

### 3.2 Academics
`academic_years`, `classes`, `subjects`, `class_student` (enrollment + `roll_number` + `enrollment_type`), `class_subject`, `class_schedules` (timetable), `attendances`, `assignments`, `assignment_submissions`, `assessment_types`, `assessments`, `assessment_results`, `unit_test_results` *(legacy, superseded — see §8)*.

### 3.3 Promotion engine
`promotion_criteria`, `student_promotions`, `promotion_batches`, `class_promotion_mappings`, plus `classes.promotes_to_class_id`.

### 3.4 Fees — **two parallel subsystems exist**
| Active (current) | Legacy (routes commented out) |
|---|---|
| `fee_structures`, `fee_structure_components`, `master_fee_components` | — |
| `student_fee_plans`, `student_fee_plan_components` | `student_fees` *(migration commented out; table never created)* |
| `fee_installments` | — |
| **`payments` + `payment_allocations`** ← the live path | **`fee_payments` + `fee_allocations`** ← created but unused by live routes |

The live money path is `FeeManagementController` → `payments` / `payment_allocations`. `FeePaymentController` and its `fee_payments`/`fee_allocations` tables are reachable only through routes that are **commented out** in `routes/admin.php:459–504`. See §8 for the decision this forces.

### 3.5 Communications
`notifications`, `notification_deliveries`, `user_device_tokens`, `events`, `event_acknowledgments`, `contact_submissions`.

### 3.6 Media & monitoring
`gallery_albums`, `gallery_media`, `school_cameras`, `camera_permissions`, `camera_access_logs`, `camera_schedules`.

### 3.7 Platform
`modules`, `school_modules` (per-tenant feature flags + billing), `school_settings` (EAV key/value/type/category), `admin_menus` (self-referencing tree, **string PK**), `student_imports`, `student_import_errors`, `activity_logs`.

### 3.8 Schema characteristics to preserve
- **Soft deletes** on ~15 tables (`deleted_at`) — must become a Hibernate `@SQLRestriction` + soft-delete strategy, *not* physical deletes.
- **JSON columns** everywhere (`settings`, `attachments`, `permissions`, `target_ids`, `criteria_details`, `metadata`, …) — map via Hibernate `JsonType`/`@JdbcTypeCode(SqlTypes.JSON)`.
- **MySQL ENUMs** on ~30 columns — map to Java enums with explicit `@Enumerated(STRING)` and exact string values (note casing is inconsistent: `'Pending'` in fees vs `'pending'` in attendance).
- Composite unique constraints matter for business rules: `(student_id, date)` on attendance, `(assignment_id, student_id)`, `(assessment_id, student_id)`, `(school_id, from_class_id, academic_year_id)`, `(school_id, student_id, fee_structure_id)`, `(class_id, roll_number)`.
- `attendances.status` was extended to include `leave` by a later migration.

---

## 4. Endpoint inventory (401 declarations)

| Route file | Endpoints | Prefix | Middleware stack | Reachable? |
|---|---|---|---|---|
| `api.php` | 37 | `/api` | `json.response` | ✅ |
| `admin.php` | 270 | `/api` | `auth:sanctum` + `school.status` + `inject.school` | ✅ |
| `teacher.php` | 28 | `/api/teacher` | + `user.type:teacher,admin` | ⚠️ **broken — see §8** |
| `parent.php` | 19 | `/api/parent` | + `user.type:parent` | ✅ |
| `fee-management.php` | 18 | `/api/fee-management` | `auth:sanctum` + `school.status` + `inject.school` | ✅ |
| `superadmin.php` | 21 | `/api/super-admin` | `auth:sanctum` + `super.admin` | ✅ |
| `super-admin.php` | 6 | `/api/super-admin` | `auth:sanctum` + `user.type:super_admin` | ❌ **dead — never `require`d** |
| `web.php` | 2 | `/` | — | ✅ |

Functional areas, all under `/api`:
`auth`, `profile`, `contact`, `device`, `media`, `camera`, `activity-logs`, `dashboard`, `modules`, `students` (+`import`), `parents`, `teachers`, `school-settings`, `admission-number`, `roll-number`, `classes`, `attendance`, `timetable`, `events`, `subjects`, `assignments`, `assignment-submissions`, `uploads`, `student-performance`, `class-performance`, `assessment-types`, `assessments`, `assessment-results`, `gallery`, `notifications`, `admin/contact-submissions`, `admin/menus`, `academic-years`, `promotions`, `cameras`, `fee-management/*`, `super-admin/*`.

A machine-readable endpoint table with method / path / controller / auth / validation / response is being generated as `docs/ENDPOINT-INVENTORY.md` during Module 0.

---

## 5. Authentication & authorization

### 5.1 How auth works today
- **Scheme:** Sanctum personal access tokens. Token string is `"{token_id}|{plaintext_secret}"`; DB stores `SHA-256(plaintext_secret)` in `personal_access_tokens.token`.
- **Login** (`POST /api/auth/login`) requires `email` + `password` + **`user_type`** — the same email can exist under different user types, so `user_type` is part of the credential lookup. This is unusual and **must be preserved**.
- **Expiry:** `SANCTUM_TOKEN_EXPIRATION` minutes, default **1440**. Enforced by Sanctum against `created_at`, not a stored `expires_at`.
- **Refresh** (`POST /api/auth/refresh`) accepts an expired token, mints a new one, then deletes the old — deliberately in that order.
- **Logout** deletes only the current token.
- **Password hashing:** bcrypt, `BCRYPT_ROUNDS=12`, `$2y$` prefix.

### 5.2 Roles
Five `user_type` values: `super_admin`, `school_admin`, `teacher`, `parent`, `student` (plus legacy `admin`, migrated to `school_admin`). There is **no permissions table in use** — `school_admins.permissions` and `super_admins.permissions` are JSON columns that are never read by any code path. Authorization is entirely **role-string + tenant-scope**, enforced by middleware.

### 5.3 Middleware → Spring Security mapping
| Laravel middleware | Behaviour | Spring equivalent |
|---|---|---|
| `auth:sanctum` | Bearer token → user | Custom `OncePerRequestFilter` implementing the *exact* Sanctum token scheme |
| `school.status` | 403 + `SCHOOL_DEACTIVATED` if tenant inactive; skips super_admin | `HandlerInterceptor` / filter after auth |
| `inject.school` | Resolves `school_id` + current `academic_year_id` from the principal, **merges them into the request body** | Request-scoped `TenantContext` bean (see §5.4) |
| `user.type:{type}` | 403 unless `user_type` matches | `@PreAuthorize("hasRole(...)")` |
| `super.admin` | 403 unless super_admin **and** `super_admins` row exists | `@PreAuthorize` + profile check |
| `json.response` | Forces `Accept: application/json` | Not needed (Spring is JSON-first) |
| `api.cache:ttl:N,...` | Caches GET responses in Redis, keyed by URL+user+school+params | Custom interceptor over `RedisCache` |
| `track.activity` | Writes `activity_logs` async | `HandlerInterceptor` + `@Async` |
| `check.academic.year` | Blocks if no current academic year | Interceptor |

### 5.4 Tenancy — the highest-risk item
`InjectSchoolData` merges `school_id`, `academic_year_id`, `current_academic_year`, `created_by` **into the request payload**, and services then read tenancy off `$this->request->input('school_id')`.

Consequences:
1. A client can send `school_id` in the body; `merge()` overwrites it, so it is *currently* safe — but the safety is incidental, not designed.
2. Any endpoint that forgets `inject.school` gets `school_id = null` and silently queries across all tenants.
3. `created_by` is likewise client-adjacent.

**Migration decision:** replace with an explicit request-scoped `TenantContext` populated from the authenticated principal only. Client-supplied `school_id` will be ignored. This is a security improvement that does not change any correct client's behaviour (Phase 7 mandate: "do not weaken existing security").

**Note:** `InjectSchoolData` also calls `\Log::error(...)` on **every authenticated request** — a log-noise bug, not migrated.

### 5.5 Password compatibility — no reset needed
Laravel bcrypt emits `$2y$`. Spring Security's `BCryptPasswordEncoder` verifies `$2a$`/`$2b$`/`$2y$` interchangeably. **Existing password hashes will verify unchanged.** New hashes will be written at strength 12 to match `BCRYPT_ROUNDS`.

### 5.6 Token compatibility — no forced re-login
Rather than switching to JWT, the Spring implementation will **reimplement the Sanctum token format exactly** (`{id}|{secret}`, SHA-256 lookup, same table). Live mobile/web clients keep working and existing tokens stay valid. JWT would break every deployed app for no functional gain.

---

## 6. API response contract (must be preserved)

Three envelope styles coexist. They are **not** normalized during migration — Phase 6 forbids casually changing JSON shapes.

**Style A — bare object** (auth):
```json
{ "message": "Login successful", "user": {...}, "token": "...", "expires_at": "..." }
```

**Style B — `status` envelope** (most admin routes, super-admin):
```json
{ "status": "success", "data": {...}, "message": "..." }
```

**Style C — `success` envelope** (CheckUserType middleware errors, some controllers):
```json
{ "success": false, "message": "Access denied. Only parents can access this resource." }
```

Also load-bearing:
- Laravel pagination shape (`data`, `current_page`, `last_page`, `per_page`, `total`, `from`, `to`, `links`, `first_page_url`, …) — must be reproduced byte-for-byte by a custom `PageResponse`, **not** Spring's default `Page` serialization.
- Dates: `->toISOString()` in some places (`2026-08-18T09:30:00.000000Z`, 6-digit micros), plain `Y-m-d H:i:s` in others (Eloquent default). Per-field fidelity required.
- Validation failures: Laravel 422 with `{"message": "...", "errors": {"field": ["msg"]}}`.
- Cache headers `X-Cache-Status`, `X-Cache-Key`, `X-Cached-At`.
- Custom error code `SCHOOL_DEACTIVATED`.

---

## 7. Background work, integrations, files, mail

### 7.1 Scheduled jobs (`routes/console.php`) → `@Scheduled`
| Schedule | Command |
|---|---|
| every 5 min | `assessment:update-status` |
| daily 08:00 | `fees:check-due --days=0` |
| daily 09:00 | `fees:check-due --days=3` |
| daily 10:00 | `fees:check-overdue --min-days=1 --max-days=90` |
| daily 17:00 | `fees:check-due --days=1` |
| daily 18:00 | `fees:check-due-tomorrow` |
| Mondays 08:00 | `attendance:check-low --threshold=75 --days=30` |

All use `withoutOverlapping()` → needs distributed locking (ShedLock on Redis) since the app runs multiple instances.

### 7.2 Queues → Spring
31 jobs on the `database` queue driver, including a dedicated `fee-processing` queue with `tries=3`, `backoff=[30,60,120]`. Money-critical: `AllocatePayment`, `GenerateStudentFeeInstallments`, `CreateDefaultStudentFeePlans`.

**Recommendation:** keep a DB-backed queue (a `job_queue` table + polling worker with `SELECT … FOR UPDATE SKIP LOCKED`) rather than introducing Kafka/RabbitMQ. It preserves at-least-once semantics, retry/backoff, and the ops model, with no new infrastructure. `@Async` is *not* sufficient — these jobs must survive restarts.

### 7.3 Events → Listeners → Jobs
16 domain events auto-discovered from `app/Listeners`, feeding 17 notification jobs → Firebase FCM. Maps to Spring `ApplicationEventPublisher` + `@TransactionalEventListener(phase = AFTER_COMMIT)`.

**Important:** `FeeManagementService::recordPayment` deliberately fires `PaymentReceived` **after** `DB::commit()`. `AFTER_COMMIT` reproduces this exactly.

### 7.4 External integrations
| Integration | Purpose | Auth | Notes |
|---|---|---|---|
| **Firebase FCM v1** | Push notifications | Google service account JSON → OAuth2 | `google/apiclient` → Java `google-auth-library` + `RestClient` |
| **AWS S3** | File/media storage | IAM keys | `flysystem-aws-s3-v3` → AWS SDK v2 |
| **Node.js RTMP media server** | Camera live streaming | HMAC shared secret (`MEDIA_SERVER_SECRET`) + optional API token | 5s timeout; stream-key validation callback is **unauthenticated by design** (`POST /api/media/validate-stream`) |
| **SMTP / PHPMailer** | Transactional email | SMTP creds | → Spring Mail |
| **dompdf** | Fee receipt PDF | — | → OpenPDF / Flying Saucer from the same HTML |
| **Intervention Image** | Thumbnails | — | → `imgscalr` / `Thumbnailator` |

### 7.5 Files
- Uploads: `/api/uploads/single|multiple`, gallery media, student CSV import, profile photos, assignment attachments.
- Downloads: student import template, assignment submission attachments, fee receipt PDF, gallery media.
- Config in `config/upload.php`; thumbnails generated async via `GenerateThumbnail` job.

### 7.6 Email
3 Mailables (`ContactFormSubmission`, `ContactFormAutoReply`, `PasswordResetOtpMail`) with 7 Blade templates (HTML + plaintext variants). Migrate templates to **Thymeleaf** — the only place server-side templating is needed. Password reset is **OTP-based**, not link-based.

---

## 8. Ambiguities and defects found (Rule 1 — reported, not invented)

These need your decision or acknowledgement. I have **not** guessed at any of them.

| # | Finding | Evidence | Proposed handling |
|---|---|---|---|
| **A1** | **`routes/teacher.php` grouping is broken.** `user.type:teacher,admin` passes `"teacher,admin"` as a *single* string to `CheckUserType`, which does a strict `!==` comparison. No user has `user_type === "teacher,admin"`, so **all 28 teacher routes return 403**. | `CheckUserType.php` signature `handle($request, $next, string $userType)` + strict compare | Migrate as **`hasAnyRole('teacher','admin')`** (the evident intent) and flag it. Migrating the bug verbatim would keep 28 endpoints dead. **Needs your confirmation.** |
| **A2** | **`routes/super-admin.php` is dead code** — never `require`d by `api.php`. Its 6 endpoints (notification delivery-issues, super-admin stats, Firebase diagnostics) are unreachable. | `api.php:231–243` requires admin/parent/teacher/superadmin/fee-management only | Do not migrate unless you want them live. |
| **A3** | **Two fee payment subsystems.** `payments`/`payment_allocations` (live) vs `fee_payments`/`fee_allocations` (tables exist, routes commented out at `admin.php:459–504`). | Route file comments | Migrate the **live** path fully. Map the legacy tables as entities (so data is readable) but do not expose endpoints. |
| **A4** | **Orphan files** `FeeManagementController.php.new`, `FeeManagementService.php.new` are not autoloaded (`.new` extension). | filesystem | Not migrated. |
| **A5** | **`unit_test_results` table is legacy**, superseded by `assessment_results`. No model or service references it. | grep | Map as entity for data readability; no endpoints. |
| **A6** | **Duplicate migrations.** Two `create_academic_years_table` (2025-08-16, 2025-08-17) — both guarded by `Schema::hasTable`, so harmless but confusing. Also two `create_payment_allocations_table` (one commented out) and two `create_fee_structures_table`. | migrations dir | Flyway baseline collapses these into one clean schema definition; no data change. |
| **A7** | **Cache invalidation is broken.** `Cache::forget("fee_structures_{$schoolId}_*")` — `forget()` does **not** support wildcards. Every "clear cache" call in `FeeManagementService` and `AllocatePayment` is a no-op, so fee data can serve up to 300s stale after a write. | `FeeManagementService.php:1110–1129`, `AllocatePayment.php:145–163` | Implement **working** tag-based invalidation in Spring. This changes observable behaviour (data becomes fresh) but in the direction the code clearly intends. **Flagging explicitly.** |
| **A8** | **Monthly/Quarterly installment amounts divide by 12/4.** `Monthly` → 12 installments of `amount/12`; `Quarterly` → 4 of `amount/4`. So `amount` on a component is an **annual total**, despite the field being named per-frequency. Also, `One-Time` was added to the ENUM but the `switch` in `generateInstallments()` has **no `One-Time` case** → such components silently generate **zero installments**. | `FeeManagementService.php:388–406` vs migration `2025_09_09_220706` | Preserve the /12 and /4 semantics exactly. For `One-Time`, **needs your decision**: preserve the silent no-op, or generate 1 installment? |
| **A9** | **Rounding drift in installments.** `amount/12` is not rounded, so 12 monthly installments of a ₹10,000 component sum to ₹9,999.96–₹10,000.04 depending on float error. | same | Preserve using `BigDecimal` with the same division, but flag; a `HALF_UP` scale-2 with remainder-on-last-installment is the correct fix if you want it. |
| **A10** | **`AllocatePayment` has no tenant filter.** It matches installments by `student_id` only, with no `school_id` check. Safe today because `student_id` is globally unique, but a cross-tenant bug waiting to happen. | `AllocatePayment.php:71–79` | Add `school_id` filter. Behaviour-identical, safer. |
| **A11** | **`AllocatePayment` is not transactional.** Allocation rows and installment updates happen outside a transaction; a mid-loop failure leaves partial allocations, and the retry (`tries=3`) will **double-allocate**. | `AllocatePayment.php:handle()` | Wrap in `@Transactional` + idempotency guard on `payment_id`. **Money-correctness fix — recommend applying.** |
| **A12** | **No rate limiting anywhere.** No `throttle` middleware on login, password-reset OTP, or contact form. | routes | Add Bucket4j on auth + OTP + contact endpoints. Security hardening, no contract change. |
| **A13** | `students` table has **no `user_id`** — students cannot log in, yet `user_type` includes `student` and `User::student()` declares `hasOne(Student::class)` (which would need `students.user_id`). The `student` role is effectively unusable. | migrations + `User.php:64` | Migrate the role enum value; do not build student endpoints. |
| **A14** | Sanctum's `personal_access_tokens.expires_at` column exists but is **never populated**; expiry is computed from `created_at` + config. Changing `SANCTUM_TOKEN_EXPIRATION` retroactively expires or revives issued tokens. | `AuthController::checkToken` | Preserve exactly (compute from `created_at`). |

---

## 9. Target architecture

### 9.1 Stack
| Concern | Choice | Rationale |
|---|---|---|
| Runtime | **Java 21 LTS** | Virtual threads for the I/O-heavy FCM/S3/media-server calls |
| Framework | **Spring Boot 3.4.x** | Current stable line |
| Build | **Maven** | Matches the team's likely CI; single-module |
| Persistence | **Spring Data JPA / Hibernate 6** + **jOOQ-free native SQL** where needed | Rule 5: dashboard/analytics/consolidated-dues queries stay native |
| Migrations | **Flyway**, `baseline-on-migrate=true`, baseline `V1__baseline.sql` generated from the *existing* MySQL schema | Rule 7: never touches existing data |
| Security | **Spring Security 6**, custom Sanctum-compatible token filter | Keeps existing tokens valid |
| Validation | **Jakarta Bean Validation** + custom constraints | |
| Mapping | **MapStruct** | Compile-time, no reflection cost |
| JSON | **Jackson**, with a custom `LaravelPage` serializer | Contract fidelity |
| Cache | **Spring Cache over Redis (Lettuce)** with working tag invalidation | Fixes A7 |
| Scheduling | **`@Scheduled` + ShedLock (Redis)** | Reproduces `withoutOverlapping()` across instances |
| Queue | **DB-backed worker** (`SKIP LOCKED`) mirroring Laravel's `jobs` semantics | Preserves durability + retry/backoff |
| Templating | **Thymeleaf** (emails + PDF source only) | |
| PDF | **OpenPDF + Flying Saucer** | Renders the existing receipt HTML |
| Images | **Thumbnailator** | |
| Docs | **springdoc-openapi** | |
| Tests | **JUnit 5 + Mockito + Testcontainers (MySQL, Redis) + RestAssured** | |
| Observability | Actuator + Micrometer, structured JSON logs | Replaces the `/api/health` endpoint |

Deliberately **not** introduced: Kafka, RabbitMQ, Elasticsearch, a service mesh, GraphQL, Kotlin, or a multi-module Gradle build. None are justified by the source system.

### 9.2 Package layout
Organised **by feature first, layer second** — with 43 controllers and 33 services, a flat `controller/`+`service/` split would produce unnavigable 40-file directories.

```
com.schoolsaavy
├── SchoolSaavyApplication.java
├── common/
│   ├── config/          # Jackson, Redis, Async, OpenAPI, Flyway, CORS, Mail, S3
│   ├── security/        # SanctumTokenFilter, TokenService, SecurityConfig,
│   │                    #   TenantContext, TenantFilter, @PreAuthorize helpers
│   ├── tenancy/         # TenantContext, TenantAwareRepository
│   ├── web/             # ApiResponse envelopes (A/B/C), LaravelPage,
│   │                    #   GlobalExceptionHandler, ApiCacheInterceptor,
│   │                    #   ActivityTrackingInterceptor
│   ├── persistence/     # BaseEntity, SoftDeletableEntity, JsonAttributeConverter
│   ├── queue/           # JobQueue, JobWorker, @QueuedJob, RetryPolicy
│   └── util/
├── identity/            # users, schools, admins, teachers, parents, students,
│                        #   auth, profile, password-reset
├── academics/           # academic years, classes, subjects, enrollment,
│                        #   timetable, attendance
├── assessment/          # assessment types, assessments, results, performance
├── assignment/          # assignments, submissions, grading
├── promotion/           # criteria, evaluation, batches, mappings
├── fees/                # structures, components, plans, installments,
│                        #   payments, allocations, receipts
├── communication/       # notifications, FCM, device tokens, events,
│                        #   acknowledgments, contact form, mail
├── media/               # gallery, uploads, thumbnails, S3
├── monitoring/          # cameras, permissions, access logs, schedules,
│                        #   media-server client
├── platform/            # modules, school settings, admin menus,
│                        #   activity logs, student import
├── superadmin/          # school management, analytics
└── dashboard/           # aggregate dashboard + analytics endpoints
```

Each feature package contains `api/` (controller + DTOs), `domain/` (entity + enums), `repository/`, `service/`, `mapper/`.

---

## 10. PHP → Java mapping reference

| Laravel | Spring Boot |
|---|---|
| `Route::get(...)` in `routes/*.php` | `@GetMapping` on `@RestController` |
| Route group middleware | `SecurityFilterChain` matchers + `@PreAuthorize` |
| `Controller` | `@RestController` |
| `Service` | `@Service` |
| `BaseService` CRUD | Generic `AbstractCrudService<E, ID>` |
| Eloquent `Model` | `@Entity` |
| `$fillable` / `$guarded` | DTO boundary (entities never bound to requests) |
| `$casts` | `@Convert` / `@JdbcTypeCode(SqlTypes.JSON)` / `@Enumerated(STRING)` |
| `SoftDeletes` trait | `@SQLDelete` + `@SQLRestriction("deleted_at IS NULL")` |
| Query scopes (`forSchool`, `active`, `current`) | Spring Data derived queries + `Specification`s |
| `with([...])` eager loading | `@EntityGraph` / `JOIN FETCH` |
| `paginate(15)` | `Pageable` → **`LaravelPage<T>`** wrapper (contract fidelity) |
| `DB::transaction` / `beginTransaction` | `@Transactional` |
| `FormRequest` | DTO + Jakarta constraints + `@Validated` |
| `JsonResource` | MapStruct mapper → response DTO |
| Middleware | Filter / `HandlerInterceptor` |
| `Cache::remember` | `@Cacheable` |
| `event()` / Listener | `ApplicationEventPublisher` + `@TransactionalEventListener(AFTER_COMMIT)` |
| `ShouldQueue` Job | `@QueuedJob` handler + DB job table |
| `Schedule::command` | `@Scheduled` + `@SchedulerLock` |
| Artisan `Command` | `ApplicationRunner` w/ profile, or an admin endpoint |
| Mailable + Blade | `JavaMailSender` + Thymeleaf |
| `Observer` | JPA `@EntityListeners` |
| `.env` / `config/*.php` | `application.yml` + `@ConfigurationProperties` + env vars |
| `Hash::make` (bcrypt) | `BCryptPasswordEncoder(12)` |
| Sanctum token | Custom `SanctumTokenAuthenticationFilter` (same DB table + format) |
| `ValidationException` (422) | `@RestControllerAdvice` → Laravel-shaped 422 |

---

## 11. Migration plan — 10 modules

Each module ends with: compiles ✅, its tests pass ✅, endpoints verified against the PHP contract ✅, checklist row updated.

| # | Module | Scope | Endpoints | Depends on |
|---|---|---|---|---|
| **0** | **Foundation** | Maven project, `application.yml`, Flyway baseline from live schema, Docker/compose, common web layer (3 envelopes, `LaravelPage`, exception handler), `TenantContext`, cache + queue + scheduler infra, CI | — | — |
| **1** | **Identity & Auth** | All ~50 entities mapped; `users`/`schools`/profiles; Sanctum-compatible token filter; login/logout/me/refresh/check; password-reset OTP; profile; `school.status`; role authorization | ~20 | 0 |
| **2** | **Platform & Tenancy** | modules + school_modules, school_settings, admin_menus, activity_logs, `api.cache`, `track.activity`, health/actuator | ~45 | 1 |
| **3** | **Academics Core** | academic years, classes, subjects, enrollment, admission/roll numbers, timetable | ~60 | 2 |
| **4** | **Attendance** | marking (single/bulk), reports, low-attendance events + scheduled job | ~15 | 3 |
| **5** | **Assignments & Assessments** | assignments, submissions, grading, assessment types/assessments/results, performance analytics | ~70 | 3 |
| **6** | **Fees** | structures, master components, plans, installment generation, payments, allocation job, receipts PDF, due/overdue scheduled jobs | ~40 | 3 |
| **7** | **Communications** | notifications, FCM client, device tokens, events + acknowledgments, contact form, all mail | ~50 | 2 |
| **8** | **Media & Monitoring** | uploads, S3, thumbnails, gallery, cameras, permissions, access logs, media-server client | ~45 | 2 |
| **9** | **Promotion, Import, Dashboards, Super-Admin** | promotion engine, student CSV import, dashboard analytics, super-admin school mgmt + analytics | ~55 | 3,4,5,6 |

Modules 4–8 are largely independent once 3 lands, so they can be reordered to match your priorities.

### Cross-cutting deliverables (throughout)
- `docs/ENDPOINT-INVENTORY.md` — full 401-row endpoint table
- `docs/MIGRATION-MATRIX.md` — Phase 11 feature-by-feature PASS/PENDING/DEFERRED
- `docs/DECISIONS.md` — every deviation from PHP behaviour, with justification
- `README.md` — setup, env vars, DB, run, test, build, deploy
- OpenAPI spec at `/v3/api-docs` + Swagger UI

---

## 12. Assumptions made so far

1. The **existing MySQL database is authoritative** and must not be altered. Flyway baselines against it; no destructive migrations will be written.
2. **Existing API clients (mobile + web) must keep working** — hence Sanctum-format tokens, not JWT, and no JSON field renames.
3. **Existing password hashes must keep working** — verified compatible; no user resets.
4. The Node.js `media_server/` stays as-is (it is not PHP and is out of migration scope); the Spring app reimplements the **client** side of its HMAC contract.
5. The Blade **email/receipt templates** are in scope (they are user-facing output); `welcome.blade.php` is not.
6. Laravel's `sessions` table and session auth are unused by the API and will not be migrated.
7. `docker-compose.yml` and Render deployment will be reproduced for the Java app, not reused.

---

## 13. Open questions blocking nothing, but shaping the result

1. **A1 — teacher routes:** migrate the `user.type:teacher,admin` bug verbatim (28 endpoints stay 403), or implement the evident intent (`hasAnyRole`)? *Recommendation: implement the intent.*
2. **A8 — `One-Time` fee frequency:** preserve the silent zero-installment behaviour, or generate one installment on the plan start date? *Recommendation: generate one, and note it in DECISIONS.md.*
3. **A11 — payment allocation:** apply the transaction + idempotency fix? *Recommendation: yes — the current code can double-allocate money on retry.*
4. **A7 — cache invalidation:** implement working invalidation (data becomes fresher than today)? *Recommendation: yes.*
5. **A2 — dead super-admin routes:** migrate or drop? *Recommendation: drop; flag in the matrix as "intentionally removed — unreachable in source".*
6. **Module order:** the table in §11 is dependency-ordered. If a particular area (e.g. Fees) is your priority, 4–8 can be resequenced.

---

*This document is Phase 1–8 output. No Spring Boot code has been generated yet.*
