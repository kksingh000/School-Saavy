# Phase 11 — Final functionality audit

**Date:** 2026-08-20
**Source:** SchoolSaavy Laravel 12 / PHP 8.2 — `C:\Users\Keshav Singh\Desktop\SchoolSaavy-Backend_updated`
**Target:** Spring Boot 3.4.1 / Java 21 — `C:\Users\Keshav Singh\Desktop\schoolsaavy-spring`

---

## 1. The honest headline

The migration is **code-complete, and now runs — against H2, not MySQL.**

Those are two separate claims and both matter:

- **Code-complete:** all ten modules are ported. 306 endpoints, 53 entities, 624 tests passing. Nothing from the source is left unported except what §2 lists as deliberately excluded.
- **Partially verified:** the application now **starts and serves HTTP requests** against an
  in-memory database (§1.1). That found two startup-blocking defects. **It has still never
  run against MySQL.**

This is not a caveat added for form. It is the single most important fact about the current
state of the work, and it is stated first because every ✅ in the migration matrix means
*"compiles and type-checks"*, never *"observed working"*.

### What "unverified" specifically means

| | Status |
|---|---|
| Java compiles | ✅ Yes, cleanly |
| 624 tests | ✅ All passing |
| The application context starting | ✅ **Yes** — against H2 (A65, A66 found and fixed) |
| Endpoints answering real HTTP requests | ✅ Health, auth rejection, OpenAPI |
| Repository JPQL executing | ✅ Validated at `SessionFactory` build |
| `ddl-auto: validate` against the **real MySQL schema** | ❌ **Never run** |
| Flyway migrations applied to a database | ❌ **Never run** |
| Any endpoint answering a real HTTP request | ❌ **Never** |
| Any JPQL query executed | ❌ **Never** |
| Response bodies diffed against the live PHP app | ❌ **Never** |

**Why:** there is no MySQL, MariaDB, Redis or Docker on the development machine. This was
verified, not assumed — no service, nothing listening on 3306 or 6379, and `C:\xampp\mysql`
contains only a `scripts` folder with no binaries and no data directory.

### 1.1 What booting the application found

Rather than continue shipping nothing verified, the application is now started against **H2 in
MySQL compatibility mode** (`application-h2.yml`, `IntegrationTestBase`). Within minutes it
found two defects that would each have prevented production startup:

| | Finding |
|---|---|
| **A65** | **The application could not start without Redis.** Four beans — `ApiCacheStore`, `HealthController`, `ContactService`, the ShedLock `lockProvider` — took hard constructor dependencies on it. `api-cache.enabled=false` did not help: the flag was checked at call time, the bean wired unconditionally. The health endpoint an operator would use to diagnose this was itself one of the four that would not start. **Fixed** (**D-082**). |
| **A66** | **Two queries referenced a column that does not exist.** `DashboardQuery` and `PerformanceQuery` filtered on `a.deletedAt`, but `assignments` has no `deleted_at` and `Assignment` is not soft-deletable. Hibernate validates `@Query` at `SessionFactory` build time, so this was not a dashboard bug — **the whole application failed to start**. **Fixed** (**D-083**). |

Neither was reachable by the 624 unit tests or by the static schema checks: those verify
entity-against-schema, and in A66 the entity and the schema agreed with each other while a
*query* referenced something neither had.

**What H2 does not prove.** Hibernate generates H2's schema from the mappings, so they agree by
construction — this says nothing about production MySQL. Still unverified: the four
`nativeQuery = true` methods (MySQL SQL), MySQL's case-insensitive collation, `ENUM` column
constraints (H2 stores them as VARCHAR — the exact mechanism of A64), and
`PESSIMISTIC_WRITE` in the payment path.

### What the 624 tests actually cover

Almost all are **pure-logic tests**; 44 are **web-layer tests** driving real HTTP requests
through MockMvc. Not one touches persistence. They cover the calculations where
being wrong is expensive and where the answer can be pinned without a database:

| Area | Tests | Why it was worth isolating |
|---|---|---|
| Laravel pagination envelope | 16 | 13-key JSON reproduced byte-for-byte |
| Sanctum token compatibility | 20 | Deployed clients keep working |
| bcrypt verification | 6 | No password resets at cutover |
| Password reset | 17 | |
| Settings cast emulation | 34 | PHP type juggling reproduced |
| Activity tracking | 17 | |
| Academic years / admission numbers | 47 | |
| Timetable overlap | 13 | Incl. a 10,000-case equivalence grid |
| Attendance rules | 22 | |
| Grading + assessment lifecycle | 52 | |
| **Installment schedule** | 22 | **Money** |
| **Payment allocation** | 12 | **Money**, incl. a conservation invariant |
| Fee reminder scheduling | 11 | |
| Module access gate | 9 | |
| Notification audience | 12 | Who receives what |
| FCM payload | 13 | |
| Contact spam scoring | 20 | |
| Event recurrence | 16 | |
| **Camera access decision** | 22 | **Live video of children** |
| **Stream tokens** | 14 | Forgery, tampering, expiry |
| Upload storage | 22 | Mostly hostile input |
| **Promotion decision** | 20 | **Whether a child repeats a year** |
| Promotion criteria validation | 12 | |
| CSV parsing + row validation | 42 | BOM, CRLF, quoting, ragged rows |
| **Thumbnail generation** | 20 | Real image bytes, not mocks |

**What has no tests at all:** every repository, every *individual* controller, and the
services that are mostly query orchestration — dashboards, platform analytics, `ParentLinker`.
Their correctness rests on JPQL that only a real schema can exercise.

The web layer itself is now covered (**D-081**): 44 tests drive real HTTP requests through
MockMvc against the real `GlobalExceptionHandler` and the real `ObjectMapper`, pinning every
error shape, all four success envelopes, null handling, Carbon's date formats and the 13-key
paginator. That is the *translation* between an exception or a record and the wire — not proof
that a given controller throws the right exception at the right moment, which still needs a
database.

### The specific risk this creates

Three bugs of exactly this class were caught **by hand** during the work, each of which would
have failed at application startup, not at test time:

1. `Assessment` maps its year as `academicYearRef`, not `academicYear` — a JPQL query using
   the wrong name.
2. `SchoolModule` uses a nested `Status` enum, not a top-level `ModuleStatus`.
3. `School` stores a boolean `active`, not a status enum — an entire service was written
   against a field that does not exist.

Each was found by reading the entity before trusting the query. **There are almost certainly
more.** The first `ddl-auto: validate` run is where they surface — and note that `validate`
would *not* have caught A64 below, which the checks in this section did.

### Partially closed: the schema cross-check

Because that bug class is both the most likely and the most expensive, the part of it that
*can* be checked without a database now is. `EntitySchemaConsistencyTest` reflects over every
`@Entity` class, resolves the table and column each field maps to — `@Table`, `@Column`,
`@JoinColumn`, inherited `BaseEntity`/`SoftDeletableEntity` fields, and Spring Boot's
camelCase-to-snake_case default — and asserts each name against the tables and columns parsed
out of `V1__baseline_laravel_schema.sql`.

Result: **all 53 entities map to tables that exist, and all of their columns exist.** Two
things came out of writing it:

- The entity count in earlier drafts of this document said 87. That was wrong — it counted
  files *mentioning* `@Entity` (imports, javadoc, `@EntityListeners`). The real figure is
  **53 entities** against the source's 51 Eloquent models; the extra two are pivot tables
  Laravel treats as bare relations. The count is now pinned by a test.
- Ten baseline tables have no entity. Six are Laravel's own infrastructure (`cache`,
  `cache_locks`, `sessions`, `jobs`, `job_batches`, `failed_jobs`), two are inert
  (`password_resets`, superseded by `password_reset_tokens`; `unit_test_results`, referenced
  by nothing anywhere), and **two turned out to be the dead half of a duplicated fee
  subsystem** — see A63 below. Each exclusion is now listed in the test with its reason, so a
  future table cannot be skipped silently.

#### Then types, nullability and money

`ColumnTypeConsistencyTest` takes the same mappings a layer further and reports the pairings
that lose data: a date-time on a `DATE` column, a `LocalDate` on a `TIMESTAMP`, an `Integer`
on a `BIGINT`, a primitive on a nullable column, a `TINYINT(n>1)` read as a boolean, and — on
its own, because every `DECIMAL` here is money — anything but `BigDecimal` on a `DECIMAL`.
Foreign keys are compared against the *target entity's* `@Id` type rather than assumed to be
integers; `admin_menus` is keyed by a `VARCHAR(255)` slug and the first draft of that rule
flagged it wrongly. **No findings** — all 53 entities type-check (**D-079**).

#### Then enum values, which found a serious defect

`EnumMappingConsistencyTest` calls each field's converter for every Java constant and every
value the column allows, asserting a full round trip. This one **failed, on 24 fields.**

Modules 7, 8 and 9 had mapped their enums with `@Enumerated(EnumType.STRING)`, which stores
the Java constant name — but these columns hold Laravel's values: `pending`, `Teacher`,
`IT Manager`, never `PENDING`, `TEACHER`, `IT_MANAGER`. On the 22 `ENUM` columns MySQL would
reject the write in strict mode and store `''` otherwise. On `notifications.type` and
`notifications.target_type`, both `VARCHAR(255)`, **nothing would have objected** — the rows
would just have diverged from every PHP-written row beside them. Reads were broken too:
`Enum.valueOf(NotificationStatus, "pending")` throws on entirely valid data.

Modules 1–6 already used the converter pattern, and `EnumConverters`' own javadoc states the
rule; the later modules simply did not follow it. **This was a defect in this migration, not a
finding about the source** (A64). Fixed, and `@Enumerated` is now banned outright by test
(**D-078**).

#### And the patterns A64 exposed

A64 was Modules 7–9 diverging from a house pattern Modules 1–6 followed, so the other house
patterns were checked rather than assumed: every `JSON` column carries Hibernate's JSON type,
and every table with `deleted_at` has an entity that honours it. **Both pass** — 21 such
tables, 20 mapped entities, the difference being `fee_payments` (D-076). No findings
(**D-080**).

**What none of this does.** It checks names, broad types, nullability and enum values —
against *the baseline SQL*, not against a deployed database. Not lengths, not defaults, not
indexes, not charset, and not whether production actually matches the baseline. It is the
fraction of `ddl-auto: validate` that runs without a database — not a substitute for it, and
it should be deleted the day the real one can run.

The parser these depend on is itself tested (`SchemaSnapshotTest`), specifically that
`hasColumn` returns **false** for absent columns and does not mistake `KEY`/`CONSTRAINT` lines
for columns; and each check has a non-vacuity guard asserting it has something to look at.
Without those, a parser or scanner bug would turn the whole cross-check into a green no-op —
worse than not having it, because it would be believed.

---

## 2. Module-by-module

| Module | Endpoints | State |
|---|---|---|
| 0 — Foundation | — | ✅ Baseline schema, pagination, tenancy, error handling |
| 1 — Identity & Auth | 13 | ✅ Sanctum-compatible, bcrypt-compatible |
| 2 — Platform & Tenancy | 33 | ✅ Modules, settings, activity log, cache |
| 3 — Academics | 56 | ✅ Years, classes, subjects, enrolment, timetable |
| 4 — Attendance | 15 | ✅ Incl. low-attendance sweep |
| 5 — Assignments & Assessments | 68 | ✅ |
| 6 — Fees | 17 + 5 sweeps | ✅ Money paths tested as pure functions first |
| 7 — Communications | 36 + 1 sweep | ✅ Notifications, FCM, events, contact |
| 8 — Media & Monitoring | 30 + 2 sweeps | ✅ Incl. thumbnails and media-server polling |
| 9 — Promotion, Import, Dashboards, Super-Admin | 53 | ✅ |

**Deliberately not ported**, each with a stated reason:
- Topic-based FCM methods (A33) — dead code in the source.
- `routes/super-admin.php` (A59) — required by nothing; never reachable.
- 14 demo-fixture seeders (A60) — invent fictional children.
- `SuperAdminSeeder` — creates a login; belongs in provisioning.
- `dompdf` (A29) — declared in `composer.json`, referenced nowhere. No feature exists.
- `migrate-existing` roll-number renumbering (A22) — destructive.

**Nothing else is outstanding.** Thumbnails, media-server polling, the contact mailables and
the fee/attendance notification listeners all landed after the first draft of this audit.

---

## 3. Defects found: 66

Full detail in `MIGRATION-MATRIX.md`. The ones that would change a deployment decision:

### Security and privacy

| | Finding |
|---|---|
| **A43** | The caller's **full Sanctum API token** is embedded in RTMP stream URLs and cached 24h. It reads fees, attendance, everything — and lands in media-server logs, proxy logs, the response body, and any shared screenshot. **Fixed:** scoped 5-minute HMAC token. |
| **A58** | Three performance endpoints open with `Student::findOrFail($id)` — **no school filter**. Any admin can read any school's child's records by sequential id. **Fixed:** tenant-scoped. |
| **A39** | `camera_permissions` is **never consulted**; a `restricted` camera is open to every parent of that class. **Left as source behaviour** — see §4. |
| **A40** | A camera with no `room_id` is viewable by **every parent in the school**. **Fixed by default.** |
| **A32** | `getClassParents($schoolId, …)` accepts a school id and never uses it. `getSpecificUsers()` has no school filter *and* no active check. **Fixed.** |
| **A10** | Payment allocation filtered on student alone, not school. **Fixed.** |

### Data loss and money

| | Finding |
|---|---|
| **A53** | Promotion calls `$student->classes()->detach()` — **deletes every enrolment row**, erasing all history. The table has `is_active` and `left_date` for exactly this. **Fixed:** deactivate. |
| **A11/A6** | Payment allocation retried outside a transaction — **double-credits** installments. **Fixed:** atomic, locked, idempotent. |
| **A9** | 12 × (10000/12) = 9999.96. Rounding shortfall. **Preserved**, pinned by test. |
| **A8** | `One-Time` frequency bills **nothing**. **Preserved** — and the shipped `Late Fee` defaults to it. |
| **A50** | A zero-mark assignment drags down every other assignment's average. **Fixed.** |

### Silently broken features

| | Finding |
|---|---|
| **A37** | Scheduled notifications: command, job and service method all exist — **nothing triggers them**. **Fixed.** ⚠️ **See §4.** |
| **A38** | `GET /notifications/stats` returns **500**. `{id}` is declared before `stats`, so it dispatches `show("stats")` → `TypeError`. Never worked. Fixed by construction. |
| **A56** | Three of four data-consistency checks **declared and never implemented** — the endpoint reports "no issues" for problems it never looks at. **Fixed.** |
| **A27** | Installments **never become `Overdue`**, so `total_overdue_amount` is permanently ~0. **Fixed** — and reminder queries had to be widened or the fix would have silenced every overdue notification. |
| **A26** | `overdue_days` ships as a **negative fraction** (Carbon 3 made `diffIn*` signed). **Fixed.** |
| **A54** | Import creates **no parent account** when a row has a name but blank email — header-level check only, no error. **Fixed.** |
| **A51** | A promotion with no destination records as **`promoted`** and can never be applied. **Fixed:** `pending`. |
| **A52** | Manual promotion overrides need **no reason**. **Fixed:** mandatory. |
| **A60** | `DatabaseSeeder` creates a **fictional school full of fictional children** in production. **Not ported.** |

### Defects in this migration, not the source

| | Finding |
|---|---|
| **A64** | **24 enum fields** in Modules 7–9 used `@Enumerated(EnumType.STRING)`, storing `PENDING` where the column holds `pending` and `IT_MANAGER` where it holds `IT Manager`. Rejected or blanked on 22 `ENUM` columns; **silently divergent** on the two `VARCHAR` ones. Reads threw on valid data. Modules 1–6 already did this correctly. **Fixed**, and `@Enumerated` is now banned by test (**D-078**). |

### Duplicated subsystems

| | Finding |
|---|---|
| **A63** | The schema carries **two complete fee subsystems**: `payments`/`payment_allocations` and `fee_payments`/`fee_allocations`, with five models between them. Only the first is reachable — every route for `FeePaymentController` and `FeeStructureController` is commented out, and the `StudentFee` model the second depends on targets a `student_fees` table whose migration is commented out too. Established by tracing routes, not by reading models, because picking the wrong pair would mean writing payments to a table the PHP app never reads. **The live pair is ported; the dead pair is left in place, unmapped** (**D-076**). |

---

## 4. Before you deploy

Four items need a decision or an action. None is optional.

### 🔴 1. Scheduled-notification backlog (A37)

The dispatch sweep now runs every minute. **Its first run will send every scheduled
notification whose time has passed.** If the external cron was never configured — likely,
since the source never reads those rows — that backlog could be large and stale.

**Action:** before deploying, run
`SELECT COUNT(*) FROM notifications WHERE status='scheduled' AND scheduled_at < NOW();`
Clear or expire what you find.

### 🔴 2. Camera permission enforcement (A39)

Left **off**, matching the source. A `restricted` camera is currently open to every parent of
that class. Turning enforcement on would deny every parent with no approved grant — and the
table may never have been populated.

**Action:** `GET /api/cameras/access-enforcement-readiness` reports how many restricted
cameras would go dark for every parent. Enable
`monitoring.camera-access.require-permission-for-restricted` when it reads zero.

### 🟠 3. Required configuration

`MEDIA_STREAM_SECRET` has **no default**. Stream token issuing refuses without it rather than
signing with an empty key. Also: `FIREBASE_PROJECT_ID`, `FIREBASE_SERVICE_ACCOUNT_PATH`,
`MEDIA_STORAGE_ROOT`, database and Redis credentials. All read from the environment; nothing
is hard-coded.

### 🟠 4. The first `ddl-auto: validate` run

This is the real verification gate. Expect mapping errors.

Table and column **names** are now checked statically on every build
(`EntitySchemaConsistencyTest`, §1) and all 53 entities pass — so the specific failure that
caught three bugs by hand should not recur. **Everything else that `validate` checks is still
unchecked:** column types, nullability, lengths, and whether the deployed database matches the
baseline at all. A `String` mapped onto a `DATETIME` passes the static check and fails here.

**Suggested order:** restore a production dump to a scratch database → run Flyway with
`baseline-on-migrate=true` (V1 will not re-run against an existing schema) → start with
`ddl-auto: validate` → fix what it reports → only then run any endpoint.

---

## 5. What still needs doing

**Before this can be called production-ready:**

1. **Schema validation** — the gate above. Names are now checked statically; types,
   nullability and the deployed schema are not.
2. **Integration tests** — **none exist.** An earlier draft of this document said they were
   written and `@Tag("integration")`-gated; that was wrong, and a grep for the tag returns
   nothing. Testcontainers is declared in the pom and unused. Writing them needs Docker.
3. **Endpoint-by-endpoint response diffing** against the live PHP app. Contract fidelity is
   argued from reading the source, not observed.
4. **Tests for repositories and individual controllers** — still zero. The shared web
   layer is now covered; each controller's own logic is not.
5. **Load testing** — several endpoints changed from queued to synchronous (promotion batches,
   imports, notification sends) on the reasoning that the work is small. That reasoning is
   sound but unmeasured.

**Nothing is deferred.** Thumbnails, media-server polling, the mailables and the
notification listeners all landed; this line previously listed them and is now stale.

---

## 6. Rule compliance

| Rule | Status |
|---|---|
| 1 — Do not guess | ✅ 66 ambiguities/defects reported, not invented around. Three of my own claims were corrected on re-reading the source; a fourth — the entity count — was corrected by a test. A63 in particular was settled by tracing routes rather than assuming which of two fee subsystems was live. |
| 2 — Do not destroy the original | ✅ `git status --porcelain` clean on every turn. The PHP project was never written to. |
| 3 — Preserve behaviour first | ✅ Bug-compatible where safe, with tests pinning the quirk. Every deviation is a numbered decision. |
| 4 — Avoid unnecessary rewrites | ✅ Structure follows the source; four helper extractions where code was duplicated 4+ times. |
| 5 — Do not blindly use JPA | ✅ Aggregates and native-shaped queries where row-loading was the source's approach. |
| 6 — Configuration separation | ✅ No hard-coded secrets. `MEDIA_STREAM_SECRET` refuses to default. |
| 7 — Preserve existing data | ✅ V1 is baseline-guarded; V2 and V3 are additive and idempotent. A53's destructive `detach()` was the one place this rule was actively at risk. |
| 8 — Production quality | 🔶 Maintainable, documented, configurable, observable. **Not yet verifiable** — see §1. |

**83 decisions** recorded in `DECISIONS.md`, each with its reasoning and its deviation status.

---

## 7. One thing worth repeating

A recurring hazard in this codebase, found **four times**: Spring applies `@Transactional`
through a proxy, so a method calling another method **on the same bean** bypasses it entirely
and the annotation does nothing — silently. No error, no warning, no transaction.

It was caught in `NotificationSender`, `NotificationDispatchScheduler`, `PromotionBatchService`
and `StudentImportService`, each fixed by extracting the transactional units into a separate
`…Writer` bean. **Worth grepping for whenever a service is added.**
