# Migration Decisions Log

Every intentional deviation from the PHP application's behaviour, with justification.
Anything not listed here is intended to be behaviourally identical to the Laravel source.

Cross-references `A1`–`A14` point at the defect inventory in
[MIGRATION-ANALYSIS.md §8](./MIGRATION-ANALYSIS.md).

**Standing instruction from the project owner (2026-08-18):** no preference expressed on
the four defect decisions, module ordering, or verification environment — the
recommendations below were applied.

---

## D-001 — Keep Sanctum's token format instead of moving to JWT
**Status:** Applied (Module 0 schema, Module 1 filter)
**Deviation:** None (compatibility-preserving)

The Spring app reimplements Sanctum's scheme exactly: token string
`{id}|{plaintext_secret}`, with `SHA-256(secret)` stored in the existing
`personal_access_tokens` table.

*Why:* switching to JWT would invalidate every token held by deployed mobile and web
clients, forcing a fleet-wide re-login, and would abandon Sanctum's server-side
revocation. There is no functional gain. Backward compatibility is a Phase 6 mandate.

---

## D-002 — Keep bcrypt; no password resets
**Status:** Applied
**Deviation:** None

Laravel emits `$2y$`-prefixed bcrypt hashes at cost 12. Spring Security's
`BCryptPasswordEncoder` verifies `$2a$`/`$2b$`/`$2y$` interchangeably, so existing
hashes validate unchanged. `schoolsaavy.auth.bcrypt-rounds` is pinned to 12 so newly
written hashes are indistinguishable from Laravel's.

---

## D-003 — Token expiry stays computed from `created_at`
**Status:** Applied
**Deviation:** None (bug-compatible)
**Ref:** A14

`personal_access_tokens.expires_at` exists but is never populated; Sanctum derives
expiry from `created_at + SANCTUM_TOKEN_EXPIRATION`. A side effect is that changing the
config value retroactively expires or revives already-issued tokens.

*Preserved as-is.* Populating `expires_at` would be more correct but would change the
behaviour of `GET /api/auth/check`, which reports `token_expires_at` to clients.

---

## D-004 — Tenancy moves from the request body to the security principal
**Status:** Applied (Module 0 `TenantContext`)
**Deviation:** **Yes — security hardening**
**Ref:** MIGRATION-ANALYSIS.md §5.4

The PHP `InjectSchoolData` middleware merged `school_id`, `academic_year_id` and
`created_by` into the *request payload*; services then read them back with
`$this->request->input('school_id')`.

Replaced by a `TenantContext` derived solely from the authenticated principal.
Client-supplied `school_id` in a request body is now ignored rather than overwritten,
and a missing tenant scope raises `MissingTenantContext` (HTTP 500) instead of
producing `WHERE school_id IS NULL` — which in the source silently queried across all
tenants on any route that omitted the middleware.

*Client impact:* none for a correct client. A client that was relying on setting
`school_id` itself was already having that value discarded.

---

## D-005 — Fix the teacher-route authorization bug
**Status:** Decided; implemented in Module 1
**Deviation:** **Yes — 28 endpoints change from 403 to functional**
**Ref:** A1

`routes/teacher.php` declares `user.type:teacher,admin`, but `CheckUserType::handle()`
takes a single `string $userType` and compares with `!==`. No user's `user_type` equals
the literal string `"teacher,admin"`, so **all 28 teacher-prefixed endpoints currently
return 403** for every caller.

Migrated as `hasAnyRole(TEACHER, SCHOOL_ADMIN)`.

*Note on the second role:* the literal in the route is `admin`, but `admin` was removed
from the `users.user_type` enum by migration `2025_08_20_182413`, which rewrote all
`admin` rows to `school_admin`. Interpreting `admin` as `school_admin` is the only
reading under which the second role means anything. `InjectSchoolData` carries a
matching `// Fixed: removed 'admin'` comment, corroborating that the route file was
simply not updated alongside the enum change.

*If strict bug-parity is preferred,* this is a one-line change in the security config.

---

## D-006 — Make payment allocation transactional and idempotent
**Status:** Decided; implemented in Module 6
**Deviation:** **Yes — money-correctness fix**
**Ref:** A11, A10

`App\Jobs\AllocatePayment::handle()` writes `payment_allocations` rows and updates
`fee_installments.paid_amount` in a loop, **outside any transaction**, with
`$tries = 3`. A failure partway through leaves partial allocations, and the retry
re-runs the whole loop from the top — **double-allocating** against installments it
already paid down.

The Spring handler:
1. runs inside `@Transactional`, so a failure rolls back cleanly;
2. carries a unique `idempotency_key` on `job_queue` (`allocate-payment:{paymentId}`),
   so a redelivery cannot allocate twice;
3. filters candidate installments by `school_id` as well as `student_id` (A10 — the
   source filtered on `student_id` alone, relying on it being globally unique).

*Client impact:* none on the happy path. Under failure, the observable difference is
that money is no longer double-counted.

---

## D-007 — Implement working cache invalidation
**Status:** Decided; implemented in Module 2 / Module 6
**Deviation:** **Yes — cached data becomes fresher**
**Ref:** A7

`FeeManagementService::clearCache()` and `AllocatePayment::clearCache()` both call
`Cache::forget("fee_structures_{$schoolId}_*")`. Laravel's `forget()` takes a literal
key and has **no wildcard support**, so every one of these calls is a no-op. Fee data
therefore serves up to 300 seconds stale after any write.

Replaced with tag-based invalidation over Redis, which actually evicts the entries the
source clearly intended to clear.

*Client impact:* reads immediately after a write now reflect the write. This is a
change in observable timing, but in the direction the source code intends; the
alternative is to knowingly ship a cache-coherency bug.

---

## D-008 — `One-Time` fee components generate one installment
**Status:** Decided; implemented in Module 6
**Deviation:** **Yes — previously generated zero installments**
**Ref:** A8

Migrations `2025_09_09_220706` / `220754` added `One-Time` to the `frequency` enum on
`fee_structure_components` and `master_fee_components`. The generator in
`FeeManagementService::generateInstallments()` switches on `Monthly`/`Quarterly`/`Yearly`
only, with **no `One-Time` branch and no default**, so such a component silently
produces no installments at all — the fee is configured but never billed.

`One-Time` now generates a single installment for the full amount, due on the fee
plan's `start_date` — identical to the existing `Yearly` branch.

---

## D-009 — Preserve the `/12` and `/4` installment division exactly
**Status:** Applied
**Deviation:** None (bug-compatible)
**Ref:** A8, A9

`Monthly` divides the component `amount` by 12 across 12 installments; `Quarterly`
divides by 4 across 4. So `amount` is an **annual total**, despite the field name
implying a per-period figure.

*Preserved exactly* — changing it would silently multiply every school's billed fees by
12 or 4.

Arithmetic moves from PHP floats to `BigDecimal`. Division uses
`divide(n, 2, RoundingMode.HALF_UP)`, matching what PHP's float arithmetic produced once
persisted into a `DECIMAL(10,2)` column. **Known residual (A9):** twelve installments of
`10000/12` sum to `9999.96`, not `10000.00`. This drift exists in the source too and is
preserved rather than fixed, because correcting it would change historical totals.
Flagged for a separate decision.

---

## D-010 — Do not migrate `routes/super-admin.php`
**Status:** Applied
**Deviation:** **Yes — 6 endpoints intentionally dropped**
**Ref:** A2

`routes/api.php` requires `admin.php`, `parent.php`, `teacher.php`, `superadmin.php` and
`fee-management.php`. It does **not** require `super-admin.php`, so that file's 6
endpoints (notification delivery-issues, super-admin notification stats, Firebase
connection test, device-token stats) have never been routable.

Recorded in the migration matrix as *intentionally removed — unreachable in source*.
Say the word and they can be added under `/api/super-admin`.

---

## D-011 — Legacy fee tables mapped, not exposed
**Status:** Applied (Module 0 schema; entities in Module 6)
**Deviation:** None
**Ref:** A3, A5

Two payment subsystems exist. The live one is `payments` + `payment_allocations`, driven
by `FeeManagementController`. The other — `fee_payments` + `fee_allocations`, driven by
`FeePaymentController` — is reachable only via routes commented out at
`routes/admin.php:459–504`.

Both are present in the Flyway baseline and will be mapped as entities so historical rows
stay readable, but **only the live path gets endpoints**. Same treatment for
`unit_test_results`, superseded by `assessment_results`.

Orphan files `FeeManagementController.php.new` and `FeeManagementService.php.new` are not
autoloaded by Composer (`.new` extension) and are not migrated.

---

## D-012 — Add rate limiting
**Status:** Decided; implemented in Module 1
**Deviation:** **Yes — new restriction**
**Ref:** A12

The source has no `throttle` middleware anywhere: login, password-reset OTP and the
public contact form are all unbounded. Bucket4j limits are applied to those three
(5/min, 3/10min, 3/hour respectively), returning HTTP 429.

Phase 7 requires not weakening security; leaving an unauthenticated OTP endpoint
unthrottled is an open credential-stuffing and mail-bomb vector. Limits are generous
enough not to affect legitimate traffic and are configurable via
`schoolsaavy.rate-limit.*` (settable to `enabled: false`).

---

## D-013 — Response envelopes are NOT normalised
**Status:** Applied
**Deviation:** None

Three envelope styles coexist in the source and all three are reproduced:

| Style | Shape | Type |
|---|---|---|
| A | `{"message": ..., "user": ..., "token": ...}` | plain DTO/map from the controller |
| B | `{"status": "success", "data": ..., "message": ...}` | `ApiResponse<T>` |
| C | `{"success": false, "message": ...}` | `SimpleResponse<T>` |

Unifying them would be cleaner but is exactly the "casually renaming JSON fields" that
Phase 6 forbids.

---

## D-014 — Laravel pagination shape reproduced verbatim
**Status:** Applied (Module 0 `LaravelPage`, 16 passing contract tests)
**Deviation:** None

Spring Data's default `Page` serialization (`content`, `pageable`, `numberOfElements`…)
is structurally incompatible with Laravel's (`data`, `current_page`, `last_page`,
`links`…). `LaravelPage<T>` reproduces all 13 keys in PHP's insertion order, including
the `UrlWindow` link elision (`&laquo; Previous`, page window, `...`, `Next &raquo;`)
and RFC3986 query encoding.

---

## D-015 — Durable DB-backed queue rather than `@Async` or a broker
**Status:** Applied (Module 0 `job_queue` table)
**Deviation:** None (mechanism change, semantics preserved)

Laravel runs 31 jobs on the `database` queue driver with `$tries` and `$backoff`,
including a dedicated `fee-processing` queue. `@Async` would lose every in-flight job on
restart; Kafka or RabbitMQ would add infrastructure the system does not need.

A `job_queue` table claimed with `SELECT … FOR UPDATE SKIP LOCKED` preserves
at-least-once delivery, retry counts and backoff with no new moving parts.

A **new table** is used rather than reusing Laravel's `jobs` table so that a PHP worker
and a Spring worker can run side by side during a phased cutover without competing for
the same rows.

---

## D-016 — `withoutOverlapping()` becomes ShedLock
**Status:** Applied (Module 0 `shedlock` table)
**Deviation:** None

All 7 scheduled tasks use `->withoutOverlapping()`. Since the app runs multiple
instances, plain `@Scheduled` would fire the job once per instance. `@SchedulerLock`
over Redis reproduces single-execution semantics.

---

## D-017 — Flyway baselines; Hibernate never writes DDL
**Status:** Applied
**Deviation:** None
**Ref:** Rule 7

`spring.jpa.hibernate.ddl-auto=validate` and `spring.flyway.baseline-on-migrate=true`
with `baseline-version=1`.

On an already-migrated production database, `V1__baseline_laravel_schema.sql` is
**never executed** — Flyway just stamps the schema as being at version 1. V1 runs only
against a fresh database (local dev, CI, Testcontainers). `V2__spring_runtime_tables.sql`
is purely additive (two new tables) and safe to apply to a live database.

No destructive migration will be written.

---

## D-018 — `student` role mapped but no student endpoints
**Status:** Applied
**Deviation:** None
**Ref:** A13

`users.user_type` includes `student`, and `User::student()` declares
`hasOne(Student::class)` — which would require `students.user_id`. That column does not
exist, so students cannot authenticate and the role is unusable. The enum value is
preserved; no student-facing endpoints are built.

---

## D-019 — `InjectSchoolData`'s per-request error log is not migrated
**Status:** Applied
**Deviation:** **Yes — log noise removed**

`InjectSchoolData::handle()` calls
`\Log::error('InjectSchoolData Middleware: school_id=' . …)` on **every authenticated
request**, at ERROR severity, for a purely informational message. Not reproduced. If
this trace is wanted it belongs at DEBUG.

---

## D-021 — Password reset is unavailable to school admins (new defect A15)
**Status:** Decided; implemented with the password-reset endpoints
**Deviation:** **Yes — unblocks a locked-out role**
**Ref:** A15 (new), same root cause as A1

`PasswordResetService::sendResetLink()` gates on:

```php
if (!in_array($user->user_type, ['admin', 'teacher', 'parent'])) {
    throw new \Exception('Password reset is not available for this user type: ' . $user->user_type);
}
```

`admin` was removed from the `users.user_type` enum by migration `2025_08_20_182413`,
which rewrote every `admin` row to `school_admin`. The allow-list was never updated, so
**school admins currently cannot reset their password** — they receive HTTP 403,
`"Password reset is not available for this user type: school_admin"`.

Migrated as `{school_admin, teacher, parent}`, i.e. `admin` read as its post-migration
name. Super admins remain excluded, matching the source.

This is the third instance of the same root cause (A1 teacher routes, A15 here): a
string literal referring to the retired `admin` role. Worth a grep across the PHP
codebase before cutover.

---

## D-022 — `school.subscription_plan` stays in the login response, always null (A16)
**Status:** Applied
**Deviation:** None (bug-compatible)
**Ref:** A16 (new)

`AuthService::login()` builds the `school` block with `'subscription_plan' => $school->subscription_plan`.
**No such column exists on `schools`**, and no migration ever added it — Eloquent
returns null for the missing attribute, so the field has always serialized as
`"subscription_plan": null`.

Kept, emitting null. Dropping the key would be a contract change for any client reading
it, and inventing a value would be worse. Flagged so the field can be either removed or
actually implemented as a deliberate decision.

---

## D-023 — Parent's children list keeps its two source quirks (A17)
**Status:** Applied
**Deviation:** None (bug-compatible) — but **flagged for a decision**
**Ref:** A17 (new)

`ParentService::getParentChildren()` is a raw `DB::table('parent_student')` join. Two
consequences, both preserved in the migrated native SQL:

1. **Soft-deleted students are not filtered.** `DB::table()` bypasses Eloquent's
   `SoftDeletes` global scope, so a child with a non-null `deleted_at` still appears in
   the parent's app as long as `is_active` is true. Only `students.is_active = 1` is
   checked.
2. **A student active in two classes produces duplicate rows.** The join to
   `class_student` is one-to-many with no `DISTINCT`. The unique constraint on
   `(class_id, student_id)` does not prevent a student being active in two *different*
   classes.

Preserved rather than corrected because both changes are user-visible in the parent
mobile app — children would disappear, or a duplicate would vanish — and that is the
owner's call. **Open item:** confirm whether (1) should be tightened; it arguably leaks
deleted records.

---

## D-024 — Parent tenant resolution keeps its first-child ambiguity
**Status:** Applied
**Deviation:** None

Parents have no `school_id`. All four resolution sites in the source
(`AuthService`, `InjectSchoolData`, `CheckSchoolStatus`, `User::getSchoolId()`) derive it
as `$user->parent?->students?->first()?->school_id`.

Eloquent's `first()` on an unordered `belongsToMany` returns whatever the database yields
first — in practice pivot insertion order. Reproduced by ordering on `parent_student.id`.

A parent with children at two different schools therefore resolves to one arbitrarily.
The ambiguity is in the source and is preserved; consolidating the four copies into a
single `TenantResolver` at least makes it one behaviour instead of four.

---

## D-025 — Auth endpoints keep their bare-object error shape
**Status:** Applied
**Deviation:** None

`AuthController` wraps each action in `try/catch (\Exception)` and returns
`{"message": "Login failed", "error": "<exception message>"}` — not the
`status`/`message` envelope used elsewhere. Status codes: 401 for login and refresh,
500 for logout and `me`.

Reproduced by catching in the controller rather than letting `GlobalExceptionHandler`
emit its standard 422. Body-validation failures still produce Laravel's 422, because
`FormRequest` validation runs *before* the PHP controller body and so is never caught by
that `try`.

---

## D-026 — Empty collections are now cached
**Status:** Applied (Module 2)
**Deviation:** **Yes — cache-hit behaviour only, response bodies unchanged**
**Ref:** A7 / D-007

`ApiCacheMiddleware::shouldCacheResponse()` refuses to store a response whose
payload is empty:

```php
if (empty($data) || (isset($data['data']) && empty($data['data']))) {
    return false;
}
```

So a legitimately empty collection — a newly created school with no students, a class
with no assignments — is re-queried on **every** request and never cached.

Not reproduced. An empty result is a valid thing to cache, and the guard appears to be
a workaround for the broken invalidation that D-007 actually fixes: with wildcard
`forget()` silently doing nothing, refusing to cache emptiness was the only way a
newly created record ever showed up.

*Client impact:* none on response bodies. `X-Cache-Status` will read `HIT` in cases
where it previously always read `MISS`.

---

## D-027 — `sync()` semantics preserved on activate-all
**Status:** Applied
**Deviation:** None

`ModuleController::activateAllModules` uses Eloquent's `sync()`, not
`syncWithoutDetaching()`. `sync()` **detaches any relation not present in the supplied
set** — so activating all modules silently *removes* a school's grants for any module
that has since been deactivated in the global catalogue.

Reproduced by deleting grants whose module is no longer active. Easy to mistake for a
bug and "fix" into an upsert-only loop, which would leave orphaned grants behind.

---

## D-028 — Roll numbers allocated against the real unique constraint (A19)
**Status:** Applied (Module 3)
**Deviation:** **Yes — prevents a constraint violation**
**Ref:** A19 (new)

`ClassService::getNextRollNumber()` computes the next number as:

```php
$lastRollNumber = $class->activeStudents()->max('class_student.roll_number');
return ($lastRollNumber ?? 0) + 1;
```

It scans **active enrolments only**. But the unique key on `class_student` is
`(class_id, roll_number)` with no `is_active` predicate — it covers every row.

So if a student who held roll 10 has left (`is_active = false`) and the highest
*active* number is 9, the source hands out 10 and the insert fails with a duplicate-key
error. The larger the class turnover, the more likely it is.

The maximum is now taken across **all** enrolments, which is what the constraint
requires. Roll numbers are consequently never reused after a student leaves — already
true in the source, just now without the crash.

*If numbers should be reusable*, that is a schema change (add `is_active` to the unique
key, or scope it by academic year) and is the owner's call.

---

## D-029 — `assign-students` is additive, `assign-subjects` replaces
**Status:** Applied
**Deviation:** None

Two adjacent endpoints that read alike but behave differently, preserved as-is:

| Endpoint | Eloquent call | Effect |
|---|---|---|
| `POST /classes/{id}/assign-students` | `attach()` | **Additive** — existing enrolments untouched; already-enrolled students skipped |
| `POST /classes/{id}/assign-subjects` | `sync()` | **Replaces** — subjects not in the payload are detached |

A caller sending one subject id to `assign-subjects` removes every other subject from
the class. That is the existing contract, so `subject_ids` is validated as `@NotNull`
rather than `@NotEmpty` — an empty list is a meaningful instruction (clear all), not a
validation error.

---

## D-030 — `migrate-existing` reports instead of renumbering
**Status:** Applied (Module 3)
**Deviation:** **Yes — a destructive bulk operation is not performed**
**Ref:** A22

`AdmissionNumberController::migrateExistingNumbers()` rewrites existing students'
admission numbers into the current format.

Not reproduced. Admission numbers are external identifiers: they appear on printed
records, transfer certificates and, in most schools, in at least one other system.
Rewriting them in bulk from an API call is irreversible and cannot be undone from the
data alone, since the previous value is not retained anywhere.

The endpoint now returns the same statistics the settings screen uses — how many numbers
exist and what the next one would be — so the operator can see the scale of a
renumbering before deciding. If bulk renumbering is genuinely wanted, it should be a
deliberate, audited migration that records the old value, not a POST.

---

## D-031 — Feedback-only grading is made reachable (A25)
**Status:** Applied (Module 5)
**Deviation:** **Yes — unblocks an advertised capability**
**Ref:** A25 (new)

`Assignment` declares two companion helpers:

```php
public function requiresNumericalMarks() {
    return in_array($this->type, ['quiz','assessment','project'])
        || !is_null($this->max_marks);
}

public function allowsFeedbackOnlyGrading() {
    return in_array($this->type, ['homework','classwork'])
        && is_null($this->max_marks);
}
```

`assignments.max_marks` is `INT NOT NULL DEFAULT 100` — it is **never null**. So the
second clause of the first method is always true and the second clause of the other is
always false. `requiresNumericalMarks()` always returns `true`;
`allowsFeedbackOnlyGrading()` always returns `false`.

The consequence: grading homework or classwork with feedback and no mark is rejected
with *"This homework assignment requires numerical marks for grading"*. The
feedback-only path in `gradeSubmission()` is dead code, and a capability the model
explicitly names cannot be used.

Migrated as the **type check alone**, which is the evident intent. Homework and
classwork now accept feedback-only grading; quiz, assessment and project still require
a mark.

*Client impact:* strictly widening — a request that previously failed now succeeds.
Nothing that worked before stops working.

---

## D-032 — `max_marks = 0` is treated as a real ceiling
**Status:** Applied
**Deviation:** **Yes — closes an accidental bypass**

The source bounds-checks with `if ($assignment->max_marks && $marks > $assignment->max_marks)`.
PHP treats `0` as falsy, so an assignment configured with `max_marks = 0` skips the
upper-bound check entirely and accepts **any** mark.

Zero is treated as a genuine ceiling here, so a mark above it is rejected. Preserving
the bypass would mean knowingly accepting out-of-range marks on a misconfigured
assignment.

---

## D-020 — Integration tests are Docker-gated
**Status:** Applied
**Deviation:** N/A (process)

No Docker daemon is available on the development machine used for this migration, so
Testcontainers-backed tests cannot run locally. They are written, tagged
`@Tag("integration")`, and bound to Maven's `verify` phase via Failsafe; `mvn test` runs
only unit and slice tests. CI (with Docker) runs `mvn verify` for the full suite.

**Consequence for Phase 11:** behavioural comparison is against the *source code* and
the schema, not against a running PHP instance. Endpoint-by-endpoint response diffing
against the live Laravel app has not been performed and is not claimed.

---

## D-033 — `overdue_days` is emitted as a positive whole number
**Status:** Applied
**Deviation:** **Yes — fixes a wrong value**
**Source:** `app/Http/Resources/ConsolidatedStudentDueResource.php`

```php
'overdue_days' => $oldestOverdueDate ? now()->diffInDays($oldestOverdueDate) : 0,
```

Laravel 12 pins `nesbot/carbon: ^3.8.4`. Carbon 3 changed the `diffIn*` family to
return **signed floats**; in Carbon 2 they returned absolute integers. Because
`$oldestOverdueDate` is by definition in the past, `now()->diffInDays(...)` now
yields a negative fractional value — roughly `-5.234` for a payment five days late.

A negative, fractional "days overdue" is wrong under any reading of the field name,
so `ConsolidatedDuesService` emits `ChronoUnit.DAYS.between(oldestOverdue, today)`,
floored at zero. Recorded as defect **A26**.

**Client impact:** a client that renders this value directly will start showing
`5` where it previously showed `-5.234`. That is the correction, not a regression.

---

## D-034 — Installments are transitioned to `Overdue` on a schedule
**Status:** Applied
**Deviation:** **Yes — adds a state transition the source lacks**
**Source:** `app/Jobs/GenerateStudentFeeInstallments.php:194`

```php
$status = $dueDate->isPast() ? 'Overdue' : 'Pending';
```

This is the **only** place an installment's status is set from date information, and
it runs once, at generation. Nothing revisits it. Since installments are generated
ahead of their due dates, essentially every row is written as `Pending` and stays
`Pending` however far past due it becomes.

The consequence is visible in the API: `ConsolidatedStudentDueResource` splits its
totals on `status`, so `total_overdue_amount` and `overdue_installments_count` are
**almost always zero** regardless of how late a student is, while
`total_pending_amount` absorbs everything. Recorded as defect **A27**.

`FeeReminderScheduler.markOverdue()` runs daily at 07:30 — ahead of the day's first
reminder — and flips `Pending` rows whose due date has passed.

**Required consequence:** the source's reminder commands filter on
`where('status', 'pending')` alone. That worked only because the status never
changed. With the transition in place, filtering on one status would silence every
overdue reminder, so `findDueOn` and `findOverdueBetween` match on **both**
`Pending` and `Overdue`. This is not optional — it is what keeps the fix from
breaking notifications.

**Note on the source's casing:** `CheckOverduePaymentsCommand` and
`CheckPaymentsDueTomorrowCommand` compare against lowercase `'pending'` while the
stored values are `'Pending'`. This works only because MySQL's default collation is
case-insensitive. Java enum matching is not, so the ports compare against the enum
constants directly.

---

## D-035 — The module subscription check is an annotation, not a per-handler call
**Status:** Applied
**Deviation:** No (structural; behaviour preserved exactly)
**Source:** `app/Http/Controllers/BaseController.php:15-43`

Every guarded handler opens with:

```php
if (!$this->checkModuleAccess('fee-management')) {
    return $this->moduleAccessDenied();
}
```

repeated verbatim — 17 times in `FeeManagementController` alone. A new endpoint added
without the preamble is silently ungated, which is the failure mode the repetition
invites.

`@RequireModule("fee-management")` on the controller class, enforced by
`ModuleAccessInterceptor`, states it once and covers every handler including ones
added later. A method-level annotation narrows or overrides it.

The refusal is byte-identical: HTTP 403 with
`{"status":"error","message":"Module not activated for your school. Please contact
administration.","code":"MODULE_ACCESS_DENIED"}`. That `code` key appears on no other
error in the API and clients switch on it, so it is reproduced rather than folded
into the standard error envelope. `ModuleAccessInterceptorTest` asserts the exact
body, including that it has exactly three keys.

**Unfixed (A18):** the check tests `status = 'active'` only. `school_modules` carries
an `expires_at` column that nothing consults, so a lapsed subscription keeps working
until someone changes the status by hand. Honouring `expires_at` would cut off
schools currently being served — a business decision, not a migration one.

---

## D-036 — Payment allocation is synchronous and transactional
**Status:** Applied
**Deviation:** **Yes — this is the D-006 fix, implemented**
**Source:** `app/Jobs/AllocatePayment.php`

The source records a payment, then dispatches `AllocatePayment` to the queue with
`$tries = 3`. The job writes allocation rows and updates `paid_amount` in a loop
**outside any transaction**. A failure partway through leaves partial allocations,
and the retry re-runs the loop from the top, **double-crediting** installments it had
already paid down (A10/A11).

`PaymentService.record()` allocates inline, inside the payment's own transaction:

1. **Atomic** — a payment and its allocations commit together or not at all.
2. **Locked** — `lockOutstandingForStudent` takes `PESSIMISTIC_WRITE`, so two
   concurrent payments for one student cannot both read the same `paid_amount`.
3. **Idempotent** — `allocate()` returns early when
   `PaymentAllocationRepository.existsByPaymentId` is true, so a retry at any level
   cannot double-credit.

Queueing bought nothing here: the work is a handful of row updates, and deferring it
cost exactly the atomicity that makes double-crediting impossible.

`PaymentReceived` still fires **after commit**, matching the source's deliberate
ordering — a rolled-back payment never tells a parent money arrived.

---

## D-037 — Installment generation is synchronous
**Status:** Applied
**Deviation:** **Yes — removes a queue hop**
**Source:** `app/Jobs/GenerateStudentFeeInstallments.php`

The source dispatches installment generation with a five-second delay "to ensure the
transaction is committed". That leaves a window in which a student fee plan exists
with nothing owed against it, and loses the schedule entirely if the job never runs.

`FeeManagementService.createPlan()` generates inline, inside the plan's transaction.

**Added guard:** regeneration refuses when any allocation already exists against the
plan (`PaymentAllocationRepository.existsForPlan`). The source deletes and recreates
installments unconditionally, which would orphan the payment audit trail for a plan
that has already taken money. `deletePlan` carries the same guard.

---

## D-038 — Pagination request helpers extracted to `RequestPagination`
**Status:** Applied
**Deviation:** No (structural)

`requestUrl(HttpServletRequest)` and `queryParams(HttpServletRequest)` had been copied
verbatim into four controllers, and each new paginated endpoint was copying them
again. They now live in `common/web/RequestPagination`. Behaviour is unchanged: the
request URL backs Laravel's `Paginator::resolveCurrentPath()` and the query map
carries the caller's filters into every generated link, minus `page`.

---

## D-039 — `NotificationTarget` models ten values, publishes five
**Status:** Applied
**Deviation:** No (fidelity fix)

`Notification::getTargetTypes()` publishes five options; `NotificationService::getRecipients()`
switches on **ten**. The extras — `parent`, `teacher`, `student`, `all_school_users`,
`class_all_users` — are how internal listeners address one person: `'target_type' => 'parent'`
appears **15 times** in the source and `'teacher'` once.

Modelling only the published five would have rejected every internally-generated
notification on write. All ten are represented; `isPublished()` marks which the config
endpoint returns.

---

## D-040 — Audience queries are school-scoped and de-duplicated
**Status:** Applied
**Deviation:** **Yes — closes a cross-tenant leak and a double-send**

**A32.** `getClassParents(int $schoolId, array $classIds)` accepts a school id and
**never uses it**, filtering on class ids alone. It works today only because class ids
are globally unique; a caller passing another tenant's class id would address that
tenant's parents. `getSpecificUsers($ids)` is worse — no school filter *and* no active
check. Every query in `NotificationAudienceRepository` is scoped by `school_id`.

**A34.** `all_school_users` and `class_all_users` build their audience with
`array_merge(parents, teachers)`. Someone who teaches at the school *and* has a child
there appears twice and is notified twice — and generates two delivery rows, so the
success/failure totals double-count them. `NotificationAudienceResolver` de-duplicates
by user id while preserving first-seen order.

**Null targeting data.** `getClassParents($schoolId, $notification->target_classes)`
passes a null `target_classes` into a parameter typed `array` — a PHP `TypeError`, i.e.
a 500. The resolver returns an empty audience and logs, and the service rejects at the
edge with a field-level validation error naming what is missing.

---

## D-041 — Notification delivery rows commit before the network calls
**Status:** Applied
**Deviation:** No (structural)

A school-wide send is hundreds of HTTP requests to Firebase taking tens of seconds.
One transaction across all of them would pin a connection for the duration and roll
back every recorded delivery if the last call failed.

Delivery rows are written and committed first; each Firebase result commits on its own
(`REQUIRES_NEW`); the totals are rolled up at the end. A crash mid-send leaves accurate
`pending` rows the retry endpoint can act on.

**This is the opposite choice from D-036** (payments), deliberately. There the work was
three row updates, atomicity was cheap, and double-crediting was the risk. Here the work
is network I/O and atomicity is unobtainable — Firebase cannot be rolled back.

**Mechanical note:** the transaction boundaries live in `NotificationDeliveryWriter`,
a separate bean. Spring applies `@Transactional` via a proxy, so a method calling
another method *on the same bean* bypasses it entirely — the annotation would have been
silently inert had both stayed on `NotificationSender`.

---

## D-042 — Dead device tokens are retired
**Status:** Applied
**Deviation:** **Yes — new behaviour**
**Ref:** A35

Firebase returns `UNREGISTERED` when an app has been uninstalled or reinstalled. The
source records the failure against the delivery row and moves on, leaving the token
active — so it fails again on every subsequent notification, indefinitely, consuming a
request each time.

`FirebaseMessagingClient` flags those responses and `NotificationSender` deactivates
the matching token rows after the send completes.

---

## D-043 — Scheduled notifications are actually dispatched
**Status:** Applied
**Deviation:** **Yes — supplies a missing trigger**
**Ref:** A37

The source has the machinery: `NotificationService::processScheduledNotifications()`,
a queued job `ProcessScheduledNotifications`, and two artisan commands. What it does not
have is a trigger — `routes/console.php` schedules seven commands (one assessment, five
fee, one attendance) and **none is a notification command**.

Unless operations run `notifications:process-scheduled` from an external cron, a
notification created with a `scheduled_at` is written `status = 'scheduled'` and sits
there. `NotificationDispatchScheduler` runs the same logic on a per-minute cron the
application owns, batched at 50 per sweep.

**⚠️ Cutover risk:** if no external cron was in place, the first run picks up *every*
scheduled notification whose time has passed and sends them all. Check for a backlog and
clear or expire it before deploying.

---

## D-044 — Recurring event expansion is capped
**Status:** Applied
**Deviation:** **Yes — rejects what was previously unbounded**
**Ref:** A30

`Event::generateRecurringEvents()` loops from `event_date` to `recurrence_end_date`
inserting a row per occurrence, with no limit. `recurrence_end_date` is validated only
as `after:event_date`, so a daily event ending ten years out inserts ~3,650 rows inside
one web request.

`EventService.MAX_OCCURRENCES` caps it at 366 — a full year of daily recurrence, the
longest series a school calendar plausibly needs. A request exceeding it is **rejected
with a message naming the field**, not silently truncated: creating 366 of the 3,650
events someone asked for would be worse than refusing.

Pinned by 16 tests, including month-end clamping (a monthly series from the 31st lands
on the 28th in February, matching Carbon's `addMonth()`) and leap-day handling.

---

## D-045 — The contact form token uses SHA-256 and a random nonce
**Status:** Applied
**Deviation:** **Yes — algorithm only; contract unchanged**

The source builds the token as `md5(config('app.key') . $timestamp . $ip)`. The token is
a single-use anti-bot nonce rather than a secret, but MD5 has no place in new code and
the client treats the value as opaque.

Now `sha256(timestamp | ip | random UUID)`. The random component means the value is not
derivable from observable inputs, which the original — with a guessable timestamp and a
known IP — was, given the app key.

Stored in Redis with the same one-hour TTL, consumed on successful submission. All three
of the source's rejecting checks are preserved: honeypot fields, the sub-one-second
timing check, and token presence.

---

## D-046 — Firebase is disabled by default rather than throwing
**Status:** Applied
**Deviation:** **Yes — changes a failure mode**

`FirebaseService::sendMessage()` throws when `FIREBASE_PROJECT_ID` or the service-account
file is missing, so a deployment without credentials surfaces a 500 on whatever request
happened to trigger a notification.

`firebase.enabled` defaults to `false`. A deployment without credentials starts cleanly
and logs what it would have sent; the delivery row records a `FIREBASE_DISABLED` failure
rather than aborting the caller's request. Credentials are read from a file path in the
environment, never inlined (Rule 6).

**Topic methods not ported (A33):** `sendToTopic`, `subscribeToTopic`,
`unsubscribeFromTopic` and the three `get*Topic()` helpers are dead code in the source —
nothing calls them.

---

## D-047 — Camera access enforcement is configurable, defaulting to source behaviour
**Status:** Applied
**Deviation:** No by default; opt-in enforcement available
**Ref:** A39, A40

Two gaps in how the source decides who may watch live video of children:

**A39 — `camera_permissions` does not gate access.** `CameraService::canParentAccessCamera()`
decides purely on class enrolment. The whole table — request, approve, reject,
`access_granted`, validity window — is **never consulted**. A camera marked
`restricted`, which by its own semantics needs an approved permission, is in practice
open to every parent of that class.

**A40 — an unassigned camera is open to everyone.** `if (!$camera->room_id) { return true; }`,
commented "might be a common area camera". An entrance or playground camera with no room
is viewable by any parent in the school. Worse, the *listing* query filters
`room_id IN (childClasses)`, so such a camera never appears in the list but can still be
streamed by anyone who knows its id.

**Both are preserved by default.** Enforcing either would immediately cut off parents who
can watch today, and there may be no permission rows to fall back on — that is a school's
decision, not a migration's. Each is governed by a flag in `CameraAccessProperties`
(`requirePermissionForRestricted`, `denyUnassignedCameras`), both defaulting to `false`.

The decision itself is a pure function, `CameraAccessRules.decide()`, with **22 tests**
covering both the preserved and the enforced form of each gap.

**Added regardless of the flags:** every access attempt — allowed *or* refused — writes a
`camera_access_logs` row. That is what the table is for.

---

## D-048 — Stream URLs carry a scoped token, not the caller's API credential
**Status:** Applied
**Deviation:** **Yes — closes a credential leak**
**Ref:** A43

`MediaController::getStreamingCredentials()` builds:

```php
$rtmpUrl = "rtmp://{$mediaServerUrl}/live/{$streamKey}?token={$encodedToken}";
```

where `$token` is the caller's **Sanctum bearer token** — their full API credential —
and caches it for 86,400 seconds. `validateStream` confirms this by resolving it with
`PersonalAccessToken::findToken()`.

That places a credential which can read fees, attendance and every other endpoint into a
URL: written verbatim to media-server access logs, to any proxy or CDN in between, into
the response body (next to the note "Keep it secure!"), and into any screenshot a parent
shares.

`StreamTokenService` issues an opaque HMAC-SHA256 token carrying only user, school,
camera, stream key and a **5-minute** expiry. It grants nothing else. Both sides of the
exchange are ported here, so the change is self-consistent and the media server — a
pass-through — needs no change.

The signing key comes from `MEDIA_STREAM_SECRET`; an unset key makes the service **refuse
to issue** rather than sign with an empty key. Verification is constant-time. **14 tests**,
including forged signatures, tampered payloads and expiry.

Parent-facing camera responses also drop `stream_url` and `rtmp_url` entirely — those are
credentials in effect, and a parent gets a signed URL from the streaming endpoint instead.

---

## D-049 — Abandoned viewing sessions are closed; lapsed permissions expire
**Status:** Applied
**Deviation:** **Yes — two new sweeps**
**Ref:** A41, A42

**A41.** A camera session is opened on stream and closed by `endSession`. A parent who
closes the app, loses signal or force-quits never calls it, leaving a row with a null
`access_end_time` and `duration_seconds` **forever**. Every such session counts as zero in
viewing reports, and an operator cannot tell an abandoned session from a live one.
`CameraMaintenanceScheduler` closes them at `start + timeout` — the last moment the session
could plausibly have been live — rather than at `now`, which would attribute hours of
watching to someone who shut their phone.

**A42.** `request_status = 'expired'` is in the ENUM and **no code path writes it**. A
`temporary` grant past its `access_end_time` keeps `approved` / `access_granted = 1`
indefinitely, so the admin list shows lapsed grants as live. A nightly sweep corrects the
stored status.

Note A42 is cosmetic rather than a hole: `CameraPermission.isActiveAt` and `hasActiveGrant`
both already refuse an out-of-window grant, so an expired permission never let anyone watch.

---

## D-050 — Uploads are stored under generated keys behind a storage interface
**Status:** Applied
**Deviation:** No (structural + hardening)

`MediaStorage` is an interface; `LocalMediaStorage` is the default. The source reaches for
Laravel's `Storage` facade directly, which works but makes the local-disk and S3 cases
indistinguishable at the call site.

What the implementation refuses:
- **Client filenames as keys.** Every file gets a generated UUID name, so
  `../../../etc/passwd` cannot escape the upload root and two `photo.jpg` uploads cannot
  collide. The client's name is kept only as a display/download label, stripped of
  separators and control characters.
- **Content types outside an allow-list.** Images and video only — HTML or a shell script
  would otherwise be stored and served back.
- **Files over the configured size**, enforced on the stream as it is copied rather than on
  a client-declared length, which can lie. A partially written oversized file is removed.

Keys are persisted; URLs are built at serialisation time, so changing bucket or adding a
CDN needs no data migration. Path resolution is re-checked against the root even for keys
read back from the database. **22 tests**, most of them hostile input.

**Tenancy note:** `GalleryService.store()` resolves and tenant-checks the album *before*
any bytes are written — otherwise a caller could have a file stored under another school's
prefix and only then be refused.

---

## D-051 — The promotion decision is a pure, tested function
**Status:** Applied
**Deviation:** No (structural)

`PromotionCriteria::evaluateStudent()` decides whether a child repeats a year, inline in
an Eloquent model. `PromotionRules.evaluate()` is the same arithmetic as a pure function
with **20 tests**, for the same reason the fee arithmetic was extracted: the answer has to
be right, has to be inspectable, and neither is served by having it interleaved with
persistence.

The rule, restated because it is easy to misread: promotion requires **all three**
individual thresholds *and* the weighted overall. Grace marks rescue **only the overall
score** — a student below the attendance bar fails however high they scored, and no amount
of grace changes that. Pinned by `graceDoesNotCoverAttendance`.

**Preserved oddity:** when a student clears every individual threshold but misses the
overall, `generatePromotionReason()` produces the message `"Failed due to: "` with a
trailing colon and nothing after it — the reason builder never mentions the overall score.
Pinned by `overallOnlyFailure` rather than tidied.

---

## D-052 — Promotion performance figures are aggregate queries
**Status:** Applied
**Deviation:** No (performance)
**Ref:** A50

The source loads **every** graded submission and **every** assessment result per student,
then loops in PHP to average them. Over a whole school that is thousands of rows per
student, per batch run. Each figure is now one aggregate query.

**A50 — a zero-mark assignment poisons the average.** `calculateAssignmentAverage()`
guards the division with `if ($submission->assignment->max_marks > 0)` but then divides the
accumulated total by `$submissions->count()` — the **unfiltered** count. One assignment with
`max_marks = 0` therefore contributes nothing to the numerator while still counting in the
denominator, dragging every other assignment's average down. Excluded from both here.

---

## D-053 — A promotion with no destination is `pending`, not `promoted`
**Status:** Applied
**Deviation:** **Yes — changes a recorded outcome**
**Ref:** A51

Destinations resolve in three steps: an explicit batch target, the criteria row's own
`to_class_id`, then `class_promotion_mappings`. When none resolves, the source still writes
`promotion_status = 'promoted'` with a null `to_class_id`. That row cannot be applied — there
is nowhere to move the student — so it shows as promoted while the student never moves, and
nothing flags it.

Such a student is recorded `pending` instead, which is what it is: a decision a human still
has to make.

**A48 — "the" destination for a class is not well defined.** The unique key on
`class_promotion_mappings` is `(school_id, from_class_id, to_class_id)`, which permits
several active mappings from one class, and `promotion_order` defaults to `1` on every row.
Ordering by `(promotion_order, id)` makes the choice deterministic rather than dependent on
what the database returns first.

---

## D-054 — Overrides require a reason and cannot be silently reverted
**Status:** Applied
**Deviation:** **Yes — adds a required field**
**Ref:** A52

Two changes to manual overrides, both because this is a decision about a child's year:

1. **`override_reason` is mandatory.** The source's validation does not require one, so an
   outcome can be changed by hand with no record of why.
2. **An overridden row is never reverted by a later automatic run.**
   `StudentPromotion.applyEvaluation()` returns `false` without touching a row where
   `is_manual_override` is set. Re-running the evaluator after an administrator has decided
   would otherwise silently undo them.

The original computed figures are kept alongside the override — disagreeing with the
automatic decision does not erase the evidence for it.

**A49 — no guard against concurrent batches.** Two runs over the same year write to the same
`student_promotions` rows. `PromotionBatchRepository.hasRunInProgress` supports refusing a
second; the source has no equivalent check.

---

## D-055 — Unused promotion criteria fields are mapped but flagged
**Status:** Applied (documented, not fixed)
**Ref:** A46

`minimum_attendance_days` and `maximum_disciplinary_actions` are fillable on
`PromotionCriteria`, exposed through the API, and **never read** by `evaluateStudent()`.
There is no disciplinary-actions table for the latter to consult even in principle.

A school setting either will find it silently ignored. Both are mapped so the columns
round-trip, with the gap documented on the fields themselves. Not implemented: inventing an
evaluation rule the source never had would change who gets promoted.

**A44 — weightings are not validated at the point of use.** `validateWeightages()` exists,
checks they sum to 100, and `evaluateStudent()` never calls it. Weightings of 50/50/50
produce a weighted score up to 150 compared against a percentage threshold, and nothing
refuses it. `Weightings.sumsTo100()` exposes the check; both the over- and under-summing
cases are pinned by tests.

---

## D-056 — Applying a promotion deactivates enrolments instead of deleting them
**Status:** Applied
**Deviation:** **Yes — stops destructive data loss**
**Ref:** A53, Rule 7

`StudentPromotion::processPromotion()` calls:

```php
$this->student->classes()->detach();   // Remove from all current classes
```

`detach()` with no arguments **deletes every `class_student` row for that student** —
every past class, roll number, enrolment date, enrolment type and note. Promotion day
erases a student's entire enrolment history across the school.

The table carries `is_active` and `left_date` columns for exactly this purpose, and
`currentClass` already filters on `is_active`, so deactivating produces identical results
for every current-class query while keeping the record. `PromotionApplicationService`
deactivates and stamps `left_date`.

**Consequence that had to be handled:** the unique key is `(class_id, student_id)`, so a
student cannot hold two rows for the same class. The source's delete-then-insert sidestepped
that. Keeping history means a student returning to a class they were previously in must
*reuse* the existing row — `enrolInto()` does that rather than inserting a duplicate, which
would violate the constraint.

**Also added:** applying twice is a no-op. The source would detach and re-attach, issuing a
fresh roll number on every run.

---

## D-057 — Promotion application is per-student transactional
**Status:** Applied
**Deviation:** **Yes — changes failure behaviour**

`ProcessPromotionApplication` wraps the whole run in one transaction, and its inner `catch`
swallows per-student errors and continues. The two combine badly: a student that fails is
logged and skipped, then the outer transaction commits anyway — so the run reports success
while some students silently did not move. A failure in the outer block instead rolls back
**every** student already moved.

Each student now commits on its own, and the endpoint returns a report naming which
promotions failed and why.

---

## D-058 — Bulk evaluation runs synchronously with live counters
**Status:** Applied
**Deviation:** **Yes — removes a queue hop**

`ProcessBulkPromotionEvaluation` is a queued job. The batch row is the progress record
either way, so an admin watching `/batches/{id}/progress` sees the same thing — but a
synchronous run cannot be silently lost by a worker that never picks it up, which is the
same failure mode as A37.

Counters are written **per student** (`REQUIRES_NEW`), so progress reflects reality while
the run is under way rather than jumping from 0 to 100 at the end.

**Failure handling:** a student with no criteria configured, or no active enrolment, is
recorded `pending` rather than aborting the run. A batch should finish and report how many
it could not decide, not stop at the first gap in configuration. Only the run itself
breaking marks the batch `failed`.

**Mechanical note:** the transaction boundaries live in `PromotionBatchWriter` — the third
place in this migration where Spring's proxy-based `@Transactional` would have been silently
inert on self-invoked methods.

---

## D-059 — Import rows are validated individually, not just at header level
**Status:** Applied
**Deviation:** **Yes — catches rows the source silently half-imports**
**Ref:** A54

`StudentImportService::validateParentFields()` checks the **header row**: if the file has a
`father_name` column but no `father_email` column, the whole import is refused before a row
is read.

But a file carrying *both* columns, with `father_name` filled and `father_email` blank on
some rows, passes that check — and those rows import the student while **silently creating
no parent account**. Nobody is told.

`StudentImportRow.parse()` checks per row and reports it as a row-level error, so the file
still imports and the specific rows are listed with a reason.

**Other row-level decisions:**
- **Every** problem on a row is collected, not just the first — a person fixing a
  spreadsheet sees all of them in one pass.
- Dates accept **one** format, `YYYY-MM-DD`. Accepting several would mean guessing whether
  `03/04/2015` is March or April; a child's date of birth is not worth guessing.
- Gender accepts common spellings and casings (`M`, `Male`, `MALE`) and normalises them,
  since the file is typed by hand.
- Parent emails are lower-cased, so casing differences do not create duplicate accounts.
- A `class_section` with no `class_name` is an error rather than ignored — silently ignoring
  it leaves the student unenrolled with no explanation.

25 tests.

---

## D-060 — CSV parsing is hand-rolled and tested outright
**Status:** Applied
**Deviation:** No (implementation choice)

No CSV library. The requirement is narrow — RFC 4180 quoting, one header row, no
streaming needed — and the rules are short enough to state and test directly, which is
worth more here than a dependency: **17 tests**, including the cases that actually bite on
a file a school administrator produced in Excel.

Three of those are worth calling out because getting them wrong mis-imports silently:

- **The UTF-8 byte-order mark.** Excel prefixes exported CSVs with it. Left in place, the
  first header becomes `U+FEFF` (the byte-order mark) followed by `admission_number`, which matches nothing — so a perfectly
  valid file is rejected for "missing required columns: admission_number".
- **CRLF endings.** A stray `\r` turns the last cell of every row into `female\r`, which
  fails gender validation on every single row.
- **Ragged rows.** A row with fewer cells than headers leaves the rest absent rather than
  throwing, so the row is reported with proper field-level errors instead of crashing the
  run.

Header names are lower-cased and trimmed; unquoted fields are trimmed while quoted ones are
not, because the quotes were the author saying the whitespace matters.

---

## D-061 — Import rows commit individually
**Status:** Applied
**Deviation:** **Yes — changes failure behaviour**

Each row is written in its own transaction (`REQUIRES_NEW`). A file of five hundred
students where row 300 carries a duplicate admission number imports the other 499 and
reports the one — rather than rolling back everything, which a single enclosing
transaction would do.

Error rows are also written `REQUIRES_NEW`, so the record of *why* a row failed survives
even when the attempt that produced it marked its own transaction rollback-only.

**A file-level problem is not a row-level one.** A missing required column or an unreadable
file marks the whole import `failed` with the reason in `summary`; rows are never processed.
`completed` means the run finished, not that every row succeeded.

**Concurrency:** a second import is refused while one is running for the school. Two
concurrent imports of overlapping files race on the admission-number unique key, and the
loser's rows fail for a reason that has nothing to do with their data.

**Mechanical note:** transaction boundaries live in `StudentImportWriter` — the **fourth**
place in this migration where Spring's proxy-based `@Transactional` would have been
silently inert on self-invoked methods. Worth a grep during review.

---

## D-062 — The uploaded file is not retained
**Status:** Applied
**Deviation:** **Yes — the source stores the file**

`student_imports.file_path` is `NOT NULL` and the source writes the uploaded CSV to storage.
That file holds every imported child's name, date of birth, address and phone number, plus
their parents' names, emails and phone numbers — and nothing ever reads it back.

The file is parsed from the request stream and discarded. `file_path` records
`"(not retained)"`, which says so plainly rather than pointing at something never written.

Nothing is lost: rejected rows are already kept individually in `student_import_errors`
with their original cells, which is what an administrator actually needs to fix and
re-upload.

---

## D-063 — Parent accounts are not created by the importer
**Status:** Deferred, deliberately
**Ref:** A55

The CSV carries three parent blocks per student, and `StudentImportRow` parses and
validates all of them. **The importer does not create parent user accounts.**

Doing so means minting user accounts with generated credentials — which is a decision about
how those people are told, what they can immediately see about a child, and what happens
when two students share a parent email. None of that should be settled silently inside a
spreadsheet import, and the source's own handling of it needs review before being
reproduced.

The parsed blocks are available on the row, so wiring this up later is a small change. The
gap is recorded in the migration matrix rather than hidden.

---

## D-064 — All four data-consistency checks are implemented
**Status:** Applied
**Deviation:** **Yes — implements three checks the source declares and never runs**
**Ref:** A56

`PromotionValidationService::validateDataConsistency()` initialises four issue categories:

```php
$issues = [
    'same_year_promotions'  => [],
    'missing_target_years'  => [],
    'orphaned_promotions'   => [],
    'duplicate_enrollments' => []
];
```

and populates **one**. The other three are returned as empty arrays, untouched — so the
endpoint reports a clean bill of health for three problems it never looks at. That is worse
than not offering the check: an administrator reads "no issues" and believes it.

All four are implemented. The category names state exactly what to look for, so the intent
is not in doubt:

- **`same_year_promotions`** — students recorded as promoted who are still enrolled in the
  class they were promoted out of. The promotion was decided but never applied, or applied
  and reversed by hand.
- **`missing_target_years`** — promotions marked promotable with no destination class. These
  cannot be applied. The port records such students `pending` instead (D-053), so this finds
  rows written by the PHP application before cutover.
- **`orphaned_promotions`** — promotion records for students no longer enrolled anywhere.
  Harmless, but it explains a batch whose promoted count exceeds the students who moved.
- **`duplicate_enrollments`** — students actively enrolled in more than one class. Nothing in
  the schema prevents it (the unique key is `(class_id, student_id)`, which stops duplicates
  *within* a class but not across them), and it makes "the student's class" ambiguous —
  which is exactly what promotion and camera access both depend on.

---

## D-065 — Promotion criteria are validated on write
**Status:** Applied
**Deviation:** **Yes — refuses configurations the source accepts**
**Ref:** A44

Two rules the source does not enforce:

1. **Weightings must sum to 100.** `validateWeightages()` exists for precisely this and is
   never called by anything. Weightings of 50/50/50 produce a weighted score up to 150,
   compared against a percentage threshold — a student can then "fail" a bar they
   mathematically cannot reach, or clear one they should not.
2. **Thresholds must fall in 0–100.** Nothing checks, so a minimum overall of 150 fails
   every student in the class with no explanation an administrator could act on.

Both are refused at configuration time. That is far kinder than discovering the effect in a
batch run across the whole school, where the symptom is a hundred inexplicable results.

**Existing rows are not rejected on read.** Schools may already hold misconfigured criteria
written by the PHP application, and refusing to load them would break the admin screen
they need in order to fix it. The response carries `weightages_sum_to_100` instead, so a
bad row is visible rather than silently wrong.

**Deactivate, don't delete.** A `student_promotions` row records the verdict but not the
rule that produced it, so removing a criteria row would make past decisions unexplainable.
`DELETE /criteria/{id}` sets `is_active = false`; `findForClass` filters on it, so the rule
stops applying to future runs while the record survives.

---

## D-066 — A40 closed by default; A39 left open with a readiness check
**Status:** Applied
**Deviation:** **A40 yes; A39 no**
**Ref:** A39, A40

These two were previously left for the client to decide. That decision was delegated back,
so they are settled here — **differently**, because the risk profiles are not the same.

### A40 — an unassigned camera is now denied (`deny-unassigned-cameras` defaults to `true`)

The source returns `true` for any camera with no `room_id`, commented "might be a common
area camera" — so an entrance or playground camera left unassigned is viewable by **every
parent in the school**.

Closed by default, because the blast radius of closing it is unusually small: such a camera
**never appears in any parent-facing listing** (that query filters `room_id IN (childClasses)`,
which excludes nulls). No parent can discover one through the UI. Reaching it requires
already knowing the camera id, which means either a hardcoded client or someone enumerating
ids — and the second is exactly what this closes.

The narrow legitimate case — a school deliberately publishing a common-area camera — is
served properly by assigning it a room or marking it `public`, not by an unassigned camera
that is invisible in the list but streamable by id.

### A39 — permission enforcement stays off (`require-permission-for-restricted` defaults to `false`)

`camera_permissions` is never consulted by the source, so a `restricted` camera is in
practice open to every parent of that class.

**Left as source behaviour**, and this is the deliberate half. Enabling it denies every
parent who holds no approved grant — and since the table is never *read* by the source,
there is every chance it was never *populated* either. Switching it on at cutover would cut
off live access to classrooms with no warning, no fallback, and no way for a parent to tell
whether the feature broke or they lost permission.

That is a change with a data prerequisite, not a code decision, and it must not happen as a
side effect of a framework migration.

**What is provided instead:** `GET /api/cameras/access-enforcement-readiness` reports how
many restricted cameras would become unreachable if enforcement were switched on, and how
many active grants exist. A school flips the flag once that count reads zero. The decision
is now checkable rather than a guess, which is the part that was actually missing.

---

## D-067 — Parent accounts are created by the importer, with no credential
**Status:** Applied
**Deviation:** **Yes — implements what was previously deferred**
**Ref:** A55, supersedes D-063

D-063 deferred this because minting user accounts means deciding how credentials reach
people, and that is not a decision a spreadsheet import should make silently.

Resolved by **not minting a credential at all**:

- A new parent account is created with 32 random bytes from `SecureRandom`, encoded, hashed,
  and immediately discarded. It is never written to the response, the import summary, the
  log, or an email. Nobody — including whoever ran the import — can sign in as that parent.
- The parent gets in through the **existing password-reset flow**, using the email the
  school supplied. Same path a parent who forgot their password already takes: no new
  mechanism, no new attack surface, nothing to leak.

The risk was never the linking; it was inventing a credential-delivery scheme. Not inventing
one removes it.

**Two rules the linking follows:**

- **Email is the identity.** A parent with two children appears on two rows; the existing
  user is reused and simply gains another guardian link, rather than being duplicated.
  Addresses are lower-cased on parse so casing cannot split one person into two accounts.
- **A non-parent email is refused.** If the address belongs to a teacher or admin, the row
  is rejected rather than converting their account or attaching a child to it.

Linking happens inside the student's own transaction: a student imported without the parents
the file named is a half-done job, and rolling both back leaves the row reportable and
re-runnable.

---

## D-068 — Dashboard figures are aggregate queries, not parallel row loads
**Status:** Applied
**Deviation:** No (performance; shapes preserved)

`DashboardController::getSchoolAdminDashboard()` runs ten blocks through Laravel's
`Concurrency::run()`, which **forks PHP processes**. Each fork still issues its own queries
and still loads rows to count them — the parallelism distributes the cost rather than
removing it, at the price of process-spawn overhead on every dashboard load.

Each block is now one aggregate query. The sequential cost is a handful of indexed
aggregates, so there is nothing left to parallelise.

**Response shapes are preserved exactly** — `{chart_data: {...}, summary: {...}}` and
`{labels, data}` — because the admin UI binds to those keys.

**Two deliberate differences inside the shapes:**

- **The attendance graph fills gaps.** The database returns only days with attendance rows;
  every date in the 30-day window is emitted, zero-filled. A chart whose x-axis silently
  skips weekends and holidays misrepresents the shape of the trend.
- **`class_distribution` drops the colour array.** The source ships hard-coded hex colours
  in the API response. Colour is a presentation choice and belongs in the client.

**A57 — the source counts soft-deleted students.** `DB::table('students')->where('school_id', …)
->count()` ignores `deleted_at`, so a school that has withdrawn students shows a headcount
higher than it has. Excluded here.

**Role scoping:** the source branches on `user_type` inside one handler, serving admin,
teacher and parent dashboards from one route. Only the school-admin variant is ported; the
other two already exist as their own endpoints (`/api/teacher/dashboard-stats`, the parent
statistics endpoints), and duplicating them behind this route would create two sources of
truth. Recorded in the matrix.

---

## D-069 — Performance endpoints are tenant-scoped
**Status:** Applied
**Deviation:** **Yes — closes a cross-tenant read of children's records**
**Ref:** A58

`StudentPerformanceController` opens three of its handlers with an **unscoped lookup**:

```php
$student = Student::findOrFail($studentId);          // no school filter
```

`getPerformanceReport()`, `getClassPerformanceComparison()` and — on `classId` —
`getClassPerformanceAnalytics()` all do this. Any authenticated administrator can retrieve
the attendance, assignment and assessment record of a child at **any other school** by
supplying an id, and ids are sequential.

Every lookup is scoped by `TenantContext`. This is a plain cross-tenant read of children's
records; it is not preserved under any reading of "preserve behaviour".

**A 404, not a 403.** Confirming that a student id exists at another school would itself
leak, and the caller has no legitimate reason to distinguish "not yours" from "not found".

**One narrowing beyond the tenancy fix:** `class-comparison` returns the student's figures,
the class mean and their rank — but not classmates' names or individual scores. A comparison
is legitimate; handing one parent a ranked list of every child in the class is not, and the
endpoint's own purpose does not require it. `class-performance/{classId}/analytics` does
carry per-student figures, because it is admin-facing and reviewing a class means seeing who
is struggling.

**Query separation:** `PerformanceQuery` (calendar months, report cards) is kept distinct
from `StudentPerformanceQuery` (academic years, promotion decisions) even though they answer
similar questions. Sharing them would mean a change made to suit a chart could quietly alter
who gets held back a year.

---

## D-070 — Reference data ships as a Flyway migration; demo fixtures do not
**Status:** Applied
**Deviation:** **Yes — 14 of the 29 seeders are not ported**
**Ref:** A60

The source has 29 seeders. `DatabaseSeeder` runs 15 of them. They are not one kind of thing:

**Reference data** — rows the application cannot function without. `V3__reference_data.sql`
carries these:
- `modules` — the subscription catalogue. **Every `@RequireModule` slug in the Java code
  must exist here or the endpoints it guards are unreachable for every school.** All 14 were
  cross-checked against the annotations.
- `master_fee_components` — the 22 components every fee structure is assembled from.

**Demo fixtures** — invented people and their records. `CambridgeSchoolSeeder`,
`SarahJohnsonAssignmentSeeder`, `SarahJohnsonAssignmentSubmissionsSeeder`,
`CameraAnalyticsTestSeeder`, `GallerySeeder`, `SchoolSeeder`, `TeacherSeeder`,
`ParentStudentSeeder`, `AttendanceSeeder`, `AssignmentSeeder`, `AssessmentSeeder`,
`AssessmentResultSeeder`, `EventSeeder`, `TimetableSeeder`, `ClassSubjectSeeder`.

**A60:** several of these run from `DatabaseSeeder`, so a production deployment that ran
`php artisan db:seed` created a fictional school populated with fictional children,
attendance records and assignment submissions. Not reproduced.

**`SuperAdminSeeder` is excluded separately** — it creates a login. Credentials belong in a
deliberate provisioning step, not in a migration that runs automatically on every deploy.

**Idempotence:** every statement is `INSERT … ON DUPLICATE KEY UPDATE` against a UNIQUE
column, matching the source's `updateOrCreate`. Prices and `is_active` are **not** overwritten
on conflict: a school's negotiated rate, or a module an operator switched off, must survive a
redeploy.

---

## D-071 — Cross-tenant queries are isolated in their own package
**Status:** Applied
**Deviation:** No (structural)

`PlatformAnalyticsQuery` and `SchoolRepository.searchForSuperAdmin` are the only queries in
the application that deliberately span schools. Everywhere else, a missing `school_id` filter
is a bug — and this migration found four places where it was one (A10, A32, A58, and the
unscoped `getSpecificUsers`).

Keeping the legitimate cross-tenant queries in `com.schoolsaavy.superadmin.repository`, named
for what they are, means a reviewer can tell the difference at a glance instead of having to
reconstruct the intent from context.

Both are additionally guarded by `@PreAuthorize("hasRole('SUPER_ADMIN')")` **at the class
level** on their controllers, so an endpoint added to either later cannot accidentally be
reachable by a school admin.

**A59 — a whole route file is dead.** The source has two super-admin route files.
`routes/superadmin.php` is required by `api.php`; `routes/super-admin.php` is required by
**nothing** — its super-admin notification stats, Firebase connection test and device-token
stats have never been reachable. Not ported.

**One narrowing:** no platform analytics endpoint returns an individual student's or parent's
record. A platform operator has a legitimate need for "how many" and "which schools", and
none for "which child". The queries are written so they cannot produce it.

---

## D-072 — 17 notification jobs collapse into one composer plus two listeners
**Status:** Applied
**Deviation:** No (structural)

`app/Jobs/Notifications` holds **17 queued jobs**. Each repeats the same four steps —
look up the student, find their parents, assemble a payload, hand it to
`NotificationService` — and differs only in title, body, type, priority and data block.

`NotificationComposer.notifyParentsOf()` writes those four steps once and takes the rest as
arguments. `FeeNotificationListener` and `AttendanceNotificationListener` supply them.
Titles and bodies are reproduced verbatim, emoji included, because parents recognise them.

**`AFTER_COMMIT` + `@Async`.** After-commit means a rolled-back payment never tells a parent
money arrived — the ordering the source achieves by firing after `DB::commit()`. Async keeps
a slow FCM round trip off the thread that recorded the payment, which is what the queue was
for.

**Failures are logged and swallowed.** The transaction that raised the event has already
committed; letting an exception escape would achieve nothing but a stack trace on a thread
nobody is watching.

### A61 — two invalid enum values in the notification jobs

- **`SendLateNotificationJob` writes `priority => 'medium'`.** The column's ENUM is
  `low|normal|high|urgent`. MySQL coerces `'medium'` to the empty string in non-strict mode
  and rejects the write in strict mode — either way the late-arrival notification's priority
  is broken. Mapped to `normal`, which is plainly what it meant, rather than failing the
  notification. Anything else unrecognised is still rejected.
- **`SendEmergencyAlertJob` writes `type => 'emergency'`**, which is absent from
  `Notification::getTypes()`. The column is a VARCHAR so it stores, but the type never
  appears in the config endpoint or the admin dropdown. Represented so an emergency alert is
  not rejected on write; `isPublished()` keeps it out of the dropdown.

---

## D-073 — Contact-form recipients are configuration, not source code
**Status:** Applied
**Deviation:** **Yes — removes two hard-coded addresses**
**Ref:** A62

`ProcessContactFormSubmission` sends every enquiry to two addresses written into the source:

```php
Mail::to('hello@schoolsaavy.com')->send(new ContactFormSubmission($this->submission));
Mail::to('a-developer-personal-gmail@example.com')->send(new ContactFormSubmission($this->submission));
```

The second is a **personal Gmail account**. That is a Rule 6 violation and a standing
liability: the day that person leaves, sales enquiries keep arriving in a mailbox nobody at
the company controls, and changing it requires a code deploy.

Recipients now come from `schoolsaavy.mail.contact-recipients`, **with no default**. An
unconfigured deployment logs a warning naming the missing property rather than silently
mailing an address the operator did not choose.

Both emails are `@Async` and swallow failure: the submission is already stored, and a mail
outage must not turn a successful enquiry into an error page for someone evaluating the
product.

**Templates:** styles are inlined. The source's Blade views put a stylesheet in `<head>`,
which Gmail and Outlook strip — so those styles were doing nothing.

---

## D-074 — Thumbnails use the JDK, not a library
**Status:** Applied
**Deviation:** No

`ThumbnailService` keeps the source's three sizes (150 / 300 / 600) since the gallery client
requests them by name, and scales the **longest edge** to the target, preserving aspect ratio.
Built on `ImageIO`: the requirement is "scale an image down and re-encode it", which the
platform does, and ImageMagick or Thumbnailator would mean a native dependency or another jar
for about forty lines.

Four decisions worth stating:

- **No upscaling.** An image already within bounds is returned unchanged; enlarging produces
  a bigger file that looks worse.
- **`TYPE_INT_RGB` with a white fill**, not ARGB. JPEG has no alpha channel, and writing an
  ARGB image as JPEG produces colour-inverted output on some encoders; a transparent PNG
  would otherwise composite onto black.
- **Edges clamp at 1px.** A 3000×2 image scales its height to 0 by rounding, and a
  zero-height image cannot be created.
- **HEIC is accepted for upload but not thumbnailed.** The JDK cannot decode it; the client
  falls back to the original rather than the app carrying a native decoder for a format only
  some iPhones send.

**Failure returns empty, never throws.** The upload has already succeeded and the original is
intact. 20 tests, run against real encoded image bytes rather than mocks — the question is
whether the output is genuinely a correctly sized image, which a mock cannot answer.

---

## D-075 — The media server is optional and its answers are cached briefly
**Status:** Applied
**Deviation:** No

`MediaServerClient` ports `isStreamLive()` and the playback-URL builders.

**Disabled by default.** With no `media.server.base-url` configured, every stream reports
offline rather than erroring — a camera list that renders with everything marked offline is
far better than one that fails, and it matches the source's own `$this->enabled` guard.

**10-second in-memory cache**, matching the source's TTL. A camera list of twenty cameras
would otherwise make twenty HTTP calls per page load. Kept in memory rather than Redis: a
value worthless after ten seconds gains nothing from being shared across instances and would
cost a network round trip to fetch.

**This corrects a small lie.** `is_live` was previously derived from `status == ACTIVE`,
which says the camera is *configured*, not that it is *publishing*. It now asks the media
server.

**Logged at debug, not warn.** A camera that is simply not publishing is the normal case;
warning on every page load would drown the log.

---

## D-076 — The `fee_payments` / `fee_allocations` branch is not ported

**Decision:** map `payments` and `payment_allocations`; leave `fee_payments`, `fee_allocations`
and `student_fees` unmapped.

**Why this needed deciding at all.** The schema carries two complete fee subsystems side by
side, with five Eloquent models between them — `Payment`, `PaymentAllocation`, `FeePayment`,
`FeeAllocation`, `StudentFee`. Both look live from the model layer. Choosing the wrong one
means the Spring application writes payments to a table the PHP application never reads.

**What settled it — tracing routes, not reading models:**

- Every route for `FeePaymentController` is commented out in `routes/admin.php`, as is every
  route for `FeeStructureController`. Those two controllers are the only callers of
  `FeePaymentService` and `FeeStructureService::recordPayment()`, which are the only writers
  of `fee_payments`.
- `StudentFee` — which `FeePaymentService` hangs everything off — maps by convention to a
  `student_fees` table whose migration
  (`2025_07_21_023932_create_student_fees_table.php`) has its `Schema::create` commented out.
  The table has never existed. That branch could not execute even if it were routed.
- The live path is `routes/fee-management.php` → `FeeManagementController` →
  `FeeManagementService`, which uses `Payment`, `PaymentAllocation`, `student_fee_plans` and
  `fee_installments`. That is what Module 6 ports.

**A consequence worth naming:** the live `payments` table has no `receipt_number` column —
receipts belong to the dead `fee_payments`. Neither the source's live path nor this migration
has a receipt concept, which is the same conclusion A29 reached from the other direction
(`dompdf` declared, referenced nowhere).

**Not deleted, not migrated.** Rule 7: the tables stay in the baseline exactly as the source
leaves them. Unmapped is not the same as dropped, and if that branch is ever revived the data
is still there.

---

## D-077 — JPA mappings are cross-checked against the baseline SQL, statically

**Decision:** parse `V1__baseline_laravel_schema.sql` in a unit test and assert that every
`@Entity` maps to a table that exists and only names columns that exist.

**Why.** Hibernate's `ddl-auto: validate` is the real gate and it cannot run — there is no
database on this machine. Without it, a mapping that names a column the schema does not have
fails at **application startup**, in production, on the first deploy, with the context
refusing to come up. Three such bugs were caught by hand during this migration
(`Assessment.academicYearRef`, `SchoolModule.Status`, `School.active`); each was found by
reading the entity before trusting the query, which does not scale to 53 of them.

**How.** Reflection over the scanned `@Entity` classes rather than Hibernate's metamodel —
building the metamodel needs a `SessionFactory`, which needs the database this is working
around. The scanner reimplements only the mapping rules the codebase actually uses:
`@Table`, `@Column`, `@JoinColumn`, identifier unquoting (`SchoolSetting` maps
`` `key` `` because `KEY` is reserved in MySQL), inherited `BaseEntity` /
`SoftDeletableEntity` fields, inverse association sides that own no column, and Spring Boot's
camelCase-to-snake_case default.

**What it found.** All 53 entities pass. It also corrected the entity count — earlier drafts
said 87, which counted files *mentioning* `@Entity` — and surfaced the ten unmapped baseline
tables, two of which turned out to be D-076.

**What it deliberately does not do.** Names only. Not types, not nullability, not lengths, not
defaults, and not whether a deployed database matches the baseline. A `String` mapped onto a
`DATETIME` passes it. This is the fraction of `ddl-auto: validate` that runs without a
database — **not a substitute for it** — and it should be deleted the day the real one can run.

**The parser is itself tested.** `SchemaSnapshotTest` pins that `hasColumn` returns *false*
for absent columns and does not mistake `PRIMARY KEY` / `UNIQUE KEY` / `CONSTRAINT` lines for
column definitions. Without those, a parser bug would quietly turn the whole cross-check into
a green no-op — which is worse than not having it, because it would be believed.

---

## D-078 — Every enum column goes through an explicit converter; `@Enumerated` is banned

**Decision:** no entity field may use `@Enumerated`. Every enum persists through an
`AttributeConverter` built on the enum's own `getValue()` / `fromValue()`, and a test enforces
it.

**Why a blanket ban rather than "use STRING".** Both JPA strategies are wrong here:

- `@Enumerated` defaults to **ORDINAL** — the constant's *position*. Reordering a Java enum
  then silently rewrites the meaning of every stored row.
- `@Enumerated(EnumType.STRING)` stores `name()`, and in this schema `name()` is never what
  the column holds. Laravel's values are `lower_snake_case` (`demo_scheduled`,
  `conditionally_promoted`) or, in one case, title case with a space (`'IT Manager'`).

There is no case in this schema where the built-in strategy is correct, so a rule that permits
one of them is a rule that will be misapplied.

**This was not theoretical.** 24 fields across Modules 7, 8 and 9 shipped with
`@Enumerated(EnumType.STRING)`:

| | |
|---|---|
| Communications | `Notification` ×4, `NotificationDelivery`, `Event` ×3, `ContactSubmission` ×2 |
| Media & monitoring | `SchoolCamera` ×3, `CameraPermission` ×2, `CameraAccessLog`, `CameraSchedule`, `GalleryAlbum`, `GalleryMedia` ×2 |
| Promotion & import | `PromotionBatch`, `StudentPromotion` ×2, `StudentImport` |

Twenty-two map to `ENUM` columns, where MySQL rejects the write under `STRICT_TRANS_TABLES`
and stores the empty string without it. **The other two are worse:** `notifications.type` and
`notifications.target_type` are `VARCHAR(255)`, so nothing would have complained — the rows
would simply have carried `GENERAL` and `ALL_PARENTS` where every PHP-written row beside them
carries `general` and `all_parents`, and the divergence would surface as notifications that
match no filter. Reads were broken in both cases: `Enum.valueOf(NotificationStatus, "pending")`
throws on data that is perfectly valid.

**Modules 1–6 were already right** — `PaymentMethod`, `AttendanceStatus`, `AssessmentStatus`
and the rest each carry a nested converter, and `EnumConverters`' own javadoc states the rule.
The later modules simply did not follow it. This was a defect in the migration, caught by
`EnumMappingConsistencyTest`, not a finding about the source.

**The fix is mechanical because the enums were already correct.** Each of the 24 already had
`getValue()` returning the schema's literal and `fromValue(String)` parsing it — the values
were right and merely unused. Each gained a nested `@Converter` delegating to them, and each
field moved from `@Enumerated` to `@Convert`.

**One deliberate difference from `fromValue`:** the converter maps null to null rather than
calling `fromValue(null)`, which substitutes a default (`BatchStatus.CREATED`, for instance).
Defaulting is right when parsing an absent request field and wrong when reading a nullable
column — a null there means "not set", and turning it into `CREATED` would invent a state.

---

## D-079 — Column types and nullability are cross-checked too

**Decision:** extend the static schema check from names to types, nullability, and money.

**Why.** Names were the first layer (D-077) and they are not enough: a field can name a column
that exists and still be wrong about it. `ColumnTypeConsistencyTest` reports the pairings that
lose or corrupt data —

- a date-time on a `DATE` column, which invents a time of day;
- a `LocalDate` on a `TIMESTAMP`, which discards the stored one;
- an `Integer` on a `BIGINT`, which overflows silently past two billion;
- a Java primitive on a nullable column, where Hibernate either throws or substitutes zero —
  and a zero meaning "no value" is indistinguishable from a zero meaning zero;
- a `TINYINT(n>1)` mapped to a boolean, which flattens every value above 1;
- and, called out on its own, **any `DECIMAL` not held in `BigDecimal`.** Every `DECIMAL` in
  this schema is money, and floating point is the one mismatch that yields plausible wrong
  numbers rather than an error.

**Foreign keys are checked against the target's `@Id`, not assumed to be integers.** The first
draft asserted "a foreign key is an integer column" and immediately flagged
`AdminMenu.parent` — wrongly. `admin_menus` is the one table keyed by a `VARCHAR(255)` slug,
because the frontend routes on those ids, and the entity maps it correctly. The rule now
resolves the target entity's `@Id` type and compares against that, which is both correct and
strictly stronger: it would catch a `Long` foreign key pointing at that string-keyed table.

**Unknown Java types are reported, not failed.** A type with no rule means the *test* needs
extending, and saying so is more useful than a red build with no explanation — but
`everyTypeIsCovered` makes leaving one unhandled a failure in its own right, so coverage
cannot quietly erode. That is how `JsonNode` — 17 fields' worth — got a rule rather than a
silent pass.

**Result: no findings.** All 53 entities' columns type-check against the baseline. Unlike
D-078, this layer found nothing, which is worth recording as a result rather than deleting as
a test that never fired.

---

## D-080 — JSON mapping and soft deletion are checked too

**Decision:** assert that every `JSON` column carries Hibernate's JSON type, and that an
entity's soft-delete support matches its table's.

**Why these two.** A64 was not a one-off mistake; it was Modules 7–9 diverging from a house
pattern that Modules 1–6 followed. That makes every other house pattern worth checking rather
than assuming, and these are the two that fail expensively:

- **JSON.** Without `@Type(JsonType.class)`, a `Map` or `List` field on a JSON column is not a
  mapping Hibernate understands — a startup failure at best, and a payload the PHP application
  cannot read at worst. 44 JSON columns across the schema.
- **Soft deletion.** An entity on a table with `deleted_at` that does not extend
  `SoftDeletableEntity` ignores the column completely: its queries return rows the PHP
  application considers deleted, and its own deletes are permanent. Silent, and it destroys
  data — a Rule 7 risk.

**Both pass. No findings.** 21 tables carry `deleted_at` and 20 entities extend
`SoftDeletableEntity`; the difference is `fee_payments`, deliberately unmapped under D-076.

**Worth recording why the JSON check exists at all.** The manual audit that prompted it first
looked like a second A64: Modules 1–6 write `@Type(JsonType.class)` with an import, Modules 7–9
write `@org.hibernate.annotations.Type(JsonType.class)` fully qualified, and a grep for the
short form reported 30 fields as unannotated. They were all correct — the two spellings are
the same annotation. Reflection cannot be fooled that way, which is precisely the argument for
encoding this as a test rather than trusting a read-through. The spelling difference is
cosmetic and was left alone under Rule 4.

---

## D-081 — The API contract is pinned by web-layer tests, not by reading

**Decision:** drive real HTTP requests through MockMvc against the real
`GlobalExceptionHandler` and the real `ObjectMapper`, and assert the exact JSON bodies.

**Why.** Phase 6 of the brief is contract fidelity — status codes, property names, null
handling, date formats — and until now it rested entirely on *reading* the PHP source and
writing Java to match. Reading is how A64 got through: 24 fields that looked right and were
not.

**Error responses first, because they are the worst-covered part of any API.** A client
branching on `error_code`, or reading `errors.email[0]`, breaks silently when the shape
shifts, and no happy-path test ever touches it. Laravel's four coexisting envelopes make it
sharper still: the same application answers 403 with `{status, message}` from
`CheckSchoolStatus` and `{success, message}` from `CheckUserType`. Both are live contracts and
both had to survive — a test that asserted one shape everywhere would have "fixed" the
inconsistency and broken half the clients.

Twenty-five tests cover 401/403/404/405/422/429/500/502, the `(and N more errors)` summariser
including its singular/plural switch, Spring's 400 defaults overridden to Laravel's 422, and —
separately — that a 500 leaks neither the exception message nor a stack trace, and that error
bodies are still `application/json` rather than an HTML error page.

**Then the success half.** Nineteen tests cover the envelopes, null handling
(`data` present as `null`, never omitted — PHP's `json_encode` emits every attribute), the
13-key paginator over the wire with its snake_case keys and query-preserving page URLs, and
the date formats.

**The date formats are the subtlest thing in the contract.** Carbon emits six fractional
digits and a `Z`; Java's default ISO formatter omits trailing zero fractions. So Laravel's
`2026-08-18T09:30:00.000000Z` becomes `2026-08-18T09:30:00Z` — both look like timestamps, and
any client parsing with a fixed format string breaks on the difference. Also pinned: an uncast
`DATE` stays `2026-08-18` rather than being promoted to a timestamp, an uncast `DATETIME` keeps
MySQL's space separator rather than a `T`, and no date is ever emitted as a numeric epoch,
which is Jackson's default and would break every consumer at once.

**MockMvc standalone, not `@SpringBootTest`.** Real dispatch, real content negotiation, real
Jackson, real exception resolution — and no application context, no database, no server. The
controllers in these tests exist only to throw or to return a fixture. The mapper is built from
the application's own `JacksonConfig` customiser rather than a fresh default, since testing
against a default mapper would prove nothing about what ships.

**No findings.** Two assertions failed on first run and both were mine — `doesNotHaveJsonPath`
asserts a key is *absent*, where the intent was "present and null". The envelopes and the date
formats were already correct.

---

## D-082 — Redis is genuinely optional, not nominally optional

**Decision:** every Redis dependency resolves through `ObjectProvider`, and each feature
decides for itself what absence means.

**Why.** The first time this application was asked to start without Redis, it did not — and
the failure was reported as an unsatisfied dependency on a *cache* bean, which is a long way
from "you have not configured Redis". Four beans were responsible:

| Bean | What it needed Redis for |
|---|---|
| `ApiCacheStore` | response caching |
| `HealthController` | reporting Redis's status |
| `ContactService` | the single-use contact-form token |
| `SchedulingConfig.lockProvider` | distributed scheduler locks |

`ApiCacheStore` already handled Redis being *down* — it caught the exception and degraded to a
cache miss. It could not handle Redis being *absent*, because that fails at wiring time, before
any of that code runs. And `schoolsaavy.api-cache.enabled=false` did not help: the flag was
read inside `isEnabled()` and the bean was constructed regardless.

**Each case degrades differently, deliberately:**

- **Cache** — reports itself disabled; every request goes to the database. Identical to the
  outage path that already existed.
- **Health** — reports `not configured`, which is *distinct from* `not connected` and does
  **not** mark the application unhealthy. An operator running without a cache made that choice;
  configured-but-unreachable is still a fault. A health endpoint must be the most robust thing
  in the application, and this one was among the most fragile.
- **Scheduler** — falls back to the `shedlock` table, which `V2` has always created and which
  this configuration's own comment already promised as a fallback. Slower — every lock is a
  row-level write to the primary database — but correct, and adequate for a single instance.
- **Contact form** — **fails closed.** Without Redis the single-use token can neither be issued
  nor verified, and the choice is between accepting unverified submissions, which turns a
  public form into an open relay, and refusing them. Refusing is loud and fixable; the
  alternative is silent and fills the table.

**Also made lazy:** `FirebaseMessagingClient` and `MediaServerClient` built their `RestClient`
in the constructor, creating connection pools and selector threads at startup for integrations
that are disabled by default. Both now build on first use — matching the `GoogleCredentials`
field that sat immediately beside one of them and was already lazy for exactly this reason.

**This was found by starting the application, not by reading it.** No unit test can see it: the
beans construct fine when Redis *is* present, which it always was in the developer's imagination.

---

## D-083 — The application is booted against a real database in tests

**Decision:** add an H2-backed integration profile that starts the whole Spring context and
drives it over HTTP.

**Why, and why now.** 624 tests covered pure logic and wire format. **Every repository, every
controller and every JPQL query was unexercised** — the largest single gap in this migration,
and the one flagged as outstanding since the first audit. There is no MySQL and no Docker on
this machine, so the choice was between H2 and continuing to ship nothing verified.

**It found a startup-blocking bug within minutes.** `DashboardQuery.assignmentsByStatus` and
`PerformanceQuery` filtered on `a.deletedAt is null`, but `assignments` has no `deleted_at`
column and `Assignment` does not extend `SoftDeletableEntity` (**A66**).

Hibernate validates every `@Query` when it builds the `SessionFactory`. So this was not a
dashboard bug — the dashboard would never have been reached. **The entire application would
have failed to start**, in production, on the first deploy.

Worth being precise about why nothing else caught it:

- the 624 unit tests never touch a repository;
- `EntitySchemaConsistencyTest` verifies that entities match the schema — and here they did:
  `Assignment` has no `deletedAt` and `assignments` has no `deleted_at`, in agreement;
- the broken reference was in a **query**, pointing at an attribute that neither the entity nor
  the schema has. Nothing short of building the `SessionFactory` resolves that.

**What the H2 profile does and does not prove.** Hibernate generates H2's schema *from the
mappings*, so by construction they agree — this profile says nothing about whether the mappings
match production MySQL. That remains the static cross-checks' job, and neither replaces
`ddl-auto: validate` against a restored dump. Specifically still unverified: the four
`nativeQuery = true` methods, which are MySQL SQL; MySQL's case-insensitive collation, which
the source depends on; `ENUM` column constraints, which H2 stores as VARCHAR — the exact
mechanism of A64; and `PESSIMISTIC_WRITE` behaviour in the payment path.

**A green run here means the application works. It does not mean it works against production.**

