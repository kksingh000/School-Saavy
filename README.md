# SchoolSaavy API — Spring Boot

Spring Boot migration of the SchoolSaavy **Laravel 12** school-management backend.

A multi-tenant (school-per-tenant) JSON API serving the admin web app, the teacher
portal and the parent mobile app.

> ### Status: code-complete, **not yet verified against a database**
>
> All ten modules are ported — 306 endpoints, 53 JPA entities, 624 tests passing.
>
> **This application has never run against MySQL.** Hibernate's `ddl-auto: validate`
> has not been run, no Flyway migration has been applied, and no endpoint has served a
> request. Do not deploy without working through
> [`docs/FINAL-AUDIT.md`](docs/FINAL-AUDIT.md) §4 first.

---

## Requirements

| | Version | Notes |
|---|---|---|
| **Java** | **21 (LTS)** | Virtual threads are enabled; 21 is the minimum. |
| Maven | 3.9+ | Or use the bundled `./mvnw` wrapper — no local install needed. |
| MySQL | 8.0+ | The same database the Laravel app uses. |
| Redis | 6+ | Response cache and scheduler locks. |

---

## Quick start

```bash
git clone https://github.com/kksingh000/School-Saavy.git && cd School-Saavy
cp .env.example .env    # then fill in the required values below
./mvnw spring-boot:run -Dspring-boot.run.profiles=local
```

The API listens on **`http://localhost:8000`** — the same port the Laravel app used, so
existing client configuration keeps working.

---

## Configuration

All configuration is environment-driven. **No secret has a default value** — the
application fails to start rather than falling back to something insecure.

### Required

| Variable | Purpose |
|---|---|
| `DB_USERNAME` | MySQL user |
| `DB_PASSWORD` | MySQL password |
| `MEDIA_SERVER_SECRET` | HMAC secret for signing camera stream tokens |

### Auth — **must match the Laravel deployment**

| Variable | Default | Notes |
|---|---|---|
| `SANCTUM_TOKEN_EXPIRATION` | `1440` | Minutes. Expiry is computed from the token's `created_at`, so **changing this retroactively expires or revives already-issued tokens.** |
| `BCRYPT_ROUNDS` | `12` | Keep at 12 so new hashes match existing ones. |

### Everything else

| Variable | Default |
|---|---|
| `DB_HOST` / `DB_PORT` / `DB_DATABASE` | `127.0.0.1` / `3306` / `schoolsaavy` |
| `REDIS_HOST` / `REDIS_PORT` / `REDIS_PASSWORD` | `127.0.0.1` / `6379` / *(empty)* |
| `MAIL_HOST` / `MAIL_PORT` / `MAIL_USERNAME` / `MAIL_PASSWORD` | `127.0.0.1` / `2525` / — / — |
| `MAIL_CONTACT_RECIPIENTS` | — (**no default**; unset means contact enquiries are stored but nobody is emailed) |
| `FILESYSTEM_DISK` | `local` (`local` \| `s3`) |
| `AWS_BUCKET` / `AWS_DEFAULT_REGION` / `AWS_ACCESS_KEY_ID` / `AWS_SECRET_ACCESS_KEY` | — |
| `FIREBASE_PROJECT_ID` / `FIREBASE_SERVICE_ACCOUNT_PATH` | — (push notifications disabled without them) |
| `MEDIA_SERVER_URL` / `MEDIA_SERVER_PUBLIC_HOST` | `http://localhost:8002` / `localhost` |
| `CORS_ALLOWED_ORIGINS` | `*` (comma-separated list) |

Full reference: [`.env.example`](.env.example) and
[`src/main/resources/application.yml`](src/main/resources/application.yml).

---

## Database setup

### Against an existing (Laravel-migrated) database — the normal case

**Nothing to do.** Point `DB_*` at the existing database and start the app.

Flyway runs with `baseline-on-migrate=true` and `baseline-version=1`, so
`V1__baseline_laravel_schema.sql` is **never executed** against a database that already
has the Laravel schema — Flyway simply stamps it as version 1. `V2` (two new runtime
tables) and `V3` (reference data) are additive and idempotent; neither modifies or
deletes anything existing.

Hibernate runs with `ddl-auto=validate` and will **never** write DDL.

### Against a fresh database

```bash
mysql -u root -e "CREATE DATABASE schoolsaavy CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci"
./mvnw spring-boot:run -Dspring-boot.run.profiles=local
```

Flyway creates the full schema from V1 (all 92 Laravel migrations collapsed into their
final state), then V2 and V3.

**On seed data:** V3 ships the genuine reference data — the module catalogue and the
master fee components. The Laravel project's demo-fixture seeders, which invent a
fictional school full of named children with attendance records, are deliberately not
ported (A60).

---

## Running

```bash
# local development
./mvnw spring-boot:run -Dspring-boot.run.profiles=local

# production jar
./mvnw clean package
java -jar target/schoolsaavy-api-1.0.0.jar
```

---

## Tests

```bash
./mvnw test     # the whole suite — no database, no Docker
```

**624 tests, all passing.** Every one runs without infrastructure, which is both the
point and the limitation: they pin logic and wire format, never persistence.

| Area | What it pins |
|---|---|
| **Money** — installment schedules, payment allocation | Arithmetic incl. a conservation invariant and the source's rounding shortfall |
| **Promotion** | Weighted scores, grace rules, criteria validation — whether a child repeats a year |
| **Camera access & stream tokens** | The decision function for live video of children; token forgery, tampering, expiry |
| **Attendance, grading, assessments** | Status machines, thresholds, boundary cases |
| **Academic years, admission numbers, timetable** | Incl. a 10,000-case grid proving equivalence with the source's SQL predicates |
| **CSV import** | BOM, CRLF, quoting, ragged rows, per-row validation |
| **Sanctum tokens & bcrypt** | That existing tokens and `$2y$` hashes keep working — **no password resets at cutover** |
| **Error contract** (25) | Every status code and JSON error shape, over real HTTP |
| **Success contract** (19) | Envelopes, null handling, Carbon date formats, the 13-key paginator |
| **Schema cross-checks** | Table/column names, types, nullability, enum round-trips, JSON mapping, soft deletion — all against the baseline SQL |

### What has no tests

Every repository, every individual controller, and the query-orchestration services
(dashboards, platform analytics). Their correctness rests on JPQL that only a real
schema can exercise. There are **no integration tests** — Testcontainers is declared in
the pom and unused.

---

## Build & deploy

```bash
./mvnw clean package                 # -> target/schoolsaavy-api-1.0.0.jar
docker build -t schoolsaavy-api .    # container image
```

The container reads the same environment variables listed above. Health and readiness
probes are at `/actuator/health/liveness` and `/actuator/health/readiness`.

> The Laravel deployment ran migrations and seeders from its container `CMD`. This
> application runs Flyway automatically at startup instead; **do not** add a separate
> migration step.

---

## API documentation

| | |
|---|---|
| Swagger UI | `http://localhost:8000/swagger-ui.html` |
| OpenAPI JSON | `http://localhost:8000/v3/api-docs` |

The original Postman collections in the PHP repo remain valid — the migration preserves
the API contract.

---

## Migration notes

The source application is **not** being rewritten behaviourally. Preserved verbatim:

- **Auth** — Sanctum's `{id}|{secret}` token format against the existing
  `personal_access_tokens` table. Deployed clients keep working, existing tokens stay
  valid, and no user needs to reset a password.
- **API contract** — status codes, JSON field names, all **four** coexisting response
  envelope styles, Laravel's 13-key pagination shape, and Carbon's `.000000Z` timestamps.
- **Database** — schema untouched; JPA maps onto it. No destructive migrations.
- **Business rules** — including quirks such as a fee `amount` being an annual total
  divided by 12 or 4.

### Deviations

**81 decisions** are recorded in [`docs/DECISIONS.md`](docs/DECISIONS.md), each with its
reasoning and whether it changes behaviour. The consequential ones:

| ID | Change |
|---|---|
| **D-004** | Tenancy resolved from the security principal, not the request body. A missing tenant fails loudly instead of silently querying across all schools. |
| **D-005** | Fixes the `user.type:teacher,admin` bug that makes all 28 teacher endpoints return 403 in the source. |
| **D-006** | Payment allocation becomes transactional and idempotent — the source can **double-allocate money** when a job retries. |
| **D-048** | Stream access stops embedding the caller's full API token in RTMP URLs (A43). Scoped 5-minute HMAC token instead. |
| **D-056** | Promotion deactivates enrolments instead of `detach()`, which **deletes every enrolment row** a student has (A53). |
| **D-069** | Performance endpoints are tenant-scoped; the source lets any admin read any school's child by id (A58). |
| **D-078** | Every enum persists through an explicit converter. `@Enumerated` is banned by test. |

### 64 defects found in the source

Catalogued in [`docs/MIGRATION-MATRIX.md`](docs/MIGRATION-MATRIX.md) as A1–A64, each with
whether it was fixed, preserved, or left as-is with a reason.

### Reference documents

| Document | Contents |
|---|---|
| [`docs/MIGRATION-ANALYSIS.md`](docs/MIGRATION-ANALYSIS.md) | Inventory of the PHP system and the target architecture |
| [`docs/DECISIONS.md`](docs/DECISIONS.md) | All 81 decisions, with reasoning |
| [`docs/MIGRATION-MATRIX.md`](docs/MIGRATION-MATRIX.md) | Feature-by-feature mapping and every defect found |
| [`docs/FINAL-AUDIT.md`](docs/FINAL-AUDIT.md) | Audit, known gaps, and the pre-deploy checklist |

---

## Migration status

| # | Module | Endpoints | Status |
|---|---|---|---|
| **0** | Foundation — build, config, Flyway baseline, response contract, tenancy, error handling | — | ✅ |
| **1** | Identity & Auth — Sanctum tokens, login/logout/me/refresh, password reset, role guards, rate limiting | 13 | ✅ |
| **2** | Platform & Tenancy — modules/subscriptions, settings, admin menus, activity logs, cache, health | 33 | ✅ |
| **3** | Academics Core — years, classes, subjects, enrolment, admission/roll numbers, timetable | 56 | ✅ |
| **4** | Attendance — single/bulk marking, reports, events, low-attendance sweep | 15 | ✅ |
| **5** | Assignments & Assessments — assignments, submissions, grading, results, publishing | 68 | ✅ |
| **6** | Fees — structures, plans, installments, payments, allocation, reminders | 17 + 5 sweeps | ✅ |
| **7** | Communications — notifications, FCM, events, contact form | 36 + 1 sweep | ✅ |
| **8** | Media & Monitoring — uploads, gallery, thumbnails, cameras, streaming | 30 + 2 sweeps | ✅ |
| **9** | Promotion, Import, Dashboards, Super-Admin | 53 | ✅ |

**Deliberately not ported**, each with a stated reason in
[`docs/FINAL-AUDIT.md`](docs/FINAL-AUDIT.md) §2: topic-based FCM methods (dead code),
`routes/super-admin.php` (unreachable), 14 demo-fixture seeders, `dompdf` (declared and
never used), and the destructive `migrate-existing` renumbering command.

The PHP application remains the system of record and **has not been modified.**
