# SchoolSaavy API — Spring Boot

Spring Boot migration of the SchoolSaavy **Laravel 12** school-management backend.

A multi-tenant (school-per-tenant) JSON API serving the admin web app, the teacher
portal and the parent mobile app.

> **Migration status: Modules 0–5 of 10 complete (185 of ~380 endpoints).** This project is not yet a drop-in
> replacement for the PHP application. See [Migration status](#migration-status) below
> and [`docs/MIGRATION-MATRIX.md`](docs/MIGRATION-MATRIX.md) for exactly what has and
> has not been migrated.

---

## Requirements

| | Version | Notes |
|---|---|---|
| **Java** | **21 (LTS)** | Virtual threads are enabled; 21 is the minimum. |
| Maven | 3.9+ | Or use the bundled `./mvnw` wrapper — no local install needed. |
| MySQL | 8.0+ | Same database the Laravel app uses. |
| Redis | 6+ | Response cache and scheduler locks. |
| Docker | optional | Only needed to run the integration test suite. |

---

## Quick start

```bash
git clone <repo> && cd schoolsaavy-spring
cp .env.example .env    # then fill in the required values below
./mvnw spring-boot:run -Dspring-boot.run.profiles=local
```

The API listens on **`http://localhost:8000`** — the same port the Laravel app used, so
existing client configuration keeps working.

---

## Configuration

All configuration is environment-driven. **No secret has a default value** — the
application fails to start rather than falling back to something insecure (Rule 6).

### Required

| Variable | Purpose |
|---|---|
| `DB_USERNAME` | MySQL user |
| `DB_PASSWORD` | MySQL password |
| `MEDIA_SERVER_SECRET` | HMAC shared secret for the RTMP media server |

### Database

| Variable | Default |
|---|---|
| `DB_HOST` | `127.0.0.1` |
| `DB_PORT` | `3306` |
| `DB_DATABASE` | `schoolsaavy` |
| `DB_POOL_MAX` / `DB_POOL_MIN` | `20` / `5` |

### Auth — **must match the Laravel deployment**

| Variable | Default | Notes |
|---|---|---|
| `SANCTUM_TOKEN_EXPIRATION` | `1440` | Minutes. Expiry is computed from the token's `created_at`, so **changing this retroactively expires or revives already-issued tokens.** |
| `BCRYPT_ROUNDS` | `12` | Keep at 12 so new hashes match existing ones. |

### Redis, mail, storage, integrations

| Variable | Default |
|---|---|
| `REDIS_HOST` / `REDIS_PORT` / `REDIS_PASSWORD` | `127.0.0.1` / `6379` / *(empty)* |
| `MAIL_HOST` / `MAIL_PORT` / `MAIL_USERNAME` / `MAIL_PASSWORD` | `127.0.0.1` / `2525` / — / — |
| `MAIL_FROM_ADDRESS` / `MAIL_FROM_NAME` | `hello@example.com` / `SchoolSaavy` |
| `FILESYSTEM_DISK` | `local` (`local` \| `s3`) |
| `AWS_BUCKET` / `AWS_DEFAULT_REGION` / `AWS_ACCESS_KEY_ID` / `AWS_SECRET_ACCESS_KEY` | — |
| `FIREBASE_PROJECT_ID` / `FIREBASE_SERVICE_ACCOUNT_PATH` | — |
| `MEDIA_SERVER_URL` / `MEDIA_SERVER_PUBLIC_HOST` | `http://localhost:8002` / `localhost` |
| `CORS_ALLOWED_ORIGINS` | `*` (comma-separated list) |

Full reference: [`src/main/resources/application.yml`](src/main/resources/application.yml).

---

## Database setup

### Against an existing (Laravel-migrated) database — the normal case

**Nothing to do.** Point `DB_*` at the existing database and start the app.

Flyway runs with `baseline-on-migrate=true` and `baseline-version=1`, so
`V1__baseline_laravel_schema.sql` is **never executed** against a database that already
has the Laravel schema — Flyway simply stamps it as version 1. Only
`V2__spring_runtime_tables.sql` applies, and it is purely additive: it creates two new
tables (`job_queue`, `shedlock`) and modifies nothing existing.

Hibernate runs with `ddl-auto=validate` and will **never** write DDL.

### Against a fresh database

```bash
mysql -u root -e "CREATE DATABASE schoolsaavy CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci"
./mvnw spring-boot:run -Dspring-boot.run.profiles=local
```

Flyway creates the full schema from V1 (all 92 Laravel migrations, collapsed into their
final state) and then V2.

> **Seed data is not yet migrated.** The Laravel project's 29 seeders are scheduled for
> Module 9.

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
./mvnw test      # unit + slice tests — no Docker required
./mvnw verify    # adds Testcontainers integration tests — REQUIRES Docker
```

Integration tests are tagged `@Tag("integration")` and bound to Failsafe, so `mvn test`
skips them. They spin up real MySQL and Redis containers; without a Docker daemon they
will fail rather than silently pass.

**Current suite: 282 tests, all passing.** What they actually pin down:

| Suite | Covers |
|---|---|
| `LaravelPageTest` (16) | The Laravel pagination contract — key order, `from`/`to` semantics, RFC3986 encoding, `UrlWindow` link elision |
| `SanctumTokenServiceTest` (20) | Token format, SHA-256 storage, malformed-input rejection, and that expiry is derived from `created_at` |
| `BcryptCompatibilityTest` (6) | That `$2y$` hashes written by Laravel verify under Spring — **proves no password resets are needed** |
| `PasswordResetServiceTest` (17) | OTP lifecycle, expiry, and the role gate that D-021 corrects |
| `RateLimiterTest` (6) | Per-key and per-family budget isolation, and safe config fallbacks |
| `SettingValueCodecTest` (34) | PHP cast semantics for settings — notably that `(bool) "false"` is **true** |
| `ActivityTrackingInterceptorTest` (17) | Audit skip rules, module-name derivation, action/description mapping |
| `ApiCacheKeyBuilderTest` (8) | Cache-key derivation — above all, that two schools never share an entry |
| `AdminMenuServiceTest` (11) | Menu-tree nesting, breadcrumb walking, and cycle-bounded traversal |
| `AcademicYearServiceTest` (27) | Year-label arithmetic, promotion-window predicates, days-remaining clamping |
| `AdmissionNumberServiceTest` (20) | Zero-padding, sequence extraction, year-segment formatting |
| `ClassScheduleOverlapTest` (13) | Timetable conflict rule, incl. a 10k-case grid proving equivalence with the source's three SQL predicates |
| `AttendanceRulesTest` (22) | Which statuses count as attended, which notify, and percentage arithmetic incl. the 75% threshold boundary |
| `GradingRulesTest` (21) | Mark bounds, feedback-only grading (D-031), and which submission states are gradable |
| `AssessmentLifecycleTest` (31) | Clock-driven status machine, protected statuses, pass threshold, percentage, result recalculation |

**Not yet covered:** anything requiring a database. See the caveat below.

---

## Build & deploy

```bash
./mvnw clean package                 # -> target/schoolsaavy-api-1.0.0.jar
docker build -t schoolsaavy-api .    # container image
```

The container reads the same environment variables listed above. Health and readiness
probes are exposed at `/actuator/health/liveness` and `/actuator/health/readiness`.

> The Laravel deployment ran migrations and seeders from its container `CMD`. This
> application runs Flyway automatically at startup instead; **do not** add a separate
> migration step.

---

## API documentation

| | |
|---|---|
| Swagger UI | `http://localhost:8000/swagger-ui.html` |
| OpenAPI JSON | `http://localhost:8000/v3/api-docs` |

The original Postman collections live in the PHP repo under `postman_collections/` and
remain valid — the migration preserves the API contract.

---

## Migration notes

The source application is **not** being rewritten behaviourally. Preserved verbatim:

- **Auth** — Sanctum's `{id}|{secret}` token format against the existing
  `personal_access_tokens` table. Deployed clients keep working; existing tokens stay
  valid; **no user needs to reset a password** (Spring verifies Laravel's `$2y$` bcrypt
  hashes directly).
- **API contract** — status codes, JSON field names, all three response envelope styles,
  Laravel's 13-key pagination shape, and Carbon's `.000000Z` timestamp format.
- **Database** — schema untouched; JPA maps onto it. No destructive migrations.
- **Business rules** — including quirks such as fee `amount` being an annual total
  divided by 12 or 4.

### Deliberate deviations

Eight, each justified in [`docs/DECISIONS.md`](docs/DECISIONS.md). The consequential ones:

| ID | Change |
|---|---|
| **D-004** | Tenancy resolved from the security principal, not the request body. A missing tenant now fails loudly instead of silently querying across all schools. |
| **D-005** | Fixes the `user.type:teacher,admin` bug that makes **all 28 teacher endpoints return 403** today. |
| **D-006** | Payment allocation becomes transactional and idempotent — the source can **double-allocate money** when a job retries. |
| **D-007** | Cache invalidation actually works (`Cache::forget` with a `*` wildcard is a silent no-op in Laravel). |
| **D-008** | `One-Time` fee components generate an installment instead of silently generating none. |
| **D-012** | Rate limiting added to login, password-reset OTP and the contact form. |

### Reference documents

| Document | Contents |
|---|---|
| [`docs/MIGRATION-ANALYSIS.md`](docs/MIGRATION-ANALYSIS.md) | Full inventory of the PHP system, the 14 defects found (A1–A14), target architecture, and the 10-module plan. |
| [`docs/DECISIONS.md`](docs/DECISIONS.md) | Every deviation from PHP behaviour, with justification. |
| [`docs/MIGRATION-MATRIX.md`](docs/MIGRATION-MATRIX.md) | Feature-by-feature migration status. |

---

## Migration status

| # | Module | Status |
|---|---|---|
| **0** | **Foundation** — build, config, Flyway baseline, response contract, tenancy, exception handling | ✅ **Complete** |
| **1** | **Identity & Auth** — Sanctum tokens, login/logout/me/refresh/check, password reset (OTP), profile, role guards, rate limiting | ✅ **Code-complete** (13 endpoints) |
| **2** | **Platform & Tenancy** — modules/subscriptions, school settings, admin menus, activity logs, response cache, health | ✅ **Code-complete** (33 endpoints) |
| **3** | **Academics Core** — academic years, classes, subjects, enrollment, admission/roll numbers, timetable | ✅ **Code-complete** (56 endpoints) |
| **4** | **Attendance** — single/bulk marking, class & student reports, domain events, weekly low-attendance sweep | ✅ **Code-complete** (15 endpoints) |
| **5** | **Assignments & Assessments** — assignments, submissions, grading, assessment types, assessments, results, publishing, status scheduler | ✅ **Code-complete** (68 endpoints) |
| 6 | Fees | ⬜ Not started |
| 7 | Communications (notifications, FCM, events, email) | ⬜ Not started |
| 8 | Media & Monitoring (uploads, gallery, cameras) | ⬜ Not started |
| 9 | Promotion, Import, Dashboards, Super-Admin | ⬜ Not started |

**Roughly 380 endpoints remain to be migrated.** The PHP application in
`../SchoolSaavy-Backend_updated` remains the system of record and has not been modified.
