# Local development fixtures

Everything here exists to get a developer from a clean checkout to a request
that actually hits the database. Nothing in this folder is loaded by the
application, and nothing here runs automatically.

| File | What it is |
| --- | --- |
| `seed-admin.sql` | Creates a `super_admin`, a `school_admin`, a school, and the `school_admins` row that links them. Idempotent. |
| `reset.sql` | Truncates the tables the smoke test writes to. Schema untouched. |
| `smoke-test.sh` | Logs in and exercises a GET and a POST per module, printing each HTTP status. |
| `SchoolSaavy.postman_collection.json` | The same requests as a Postman collection (20 requests, 6 folders). |
| `SchoolSaavy.postman_environment.json` | `baseUrl`, the two account emails, and the fixture password. |

## Getting started

```bash
# 1. app running with the local profile on port 8000, MySQL up
mysql -u root -p schoolsaavy < docs/dev/seed-admin.sql

# 2. either
bash docs/dev/smoke-test.sh
# ...or import the two Postman files and run "01 - Auth / Login - super admin" first
```

`reset.sql` followed by `seed-admin.sql` puts the database back to the seeded
state. The smoke test and the collection both create a school and a class on
every run, so the row counts grow until you reset.

## About the credentials in here

`login.json`, `login-school-admin.json` and the Postman environment contain a
plaintext password, and `seed-admin.sql` contains its bcrypt hash. This is
deliberate and is **not** the thing that `application.yml` refuses to do.

The difference: these are not credentials for anything. They are fixture values
for two accounts that do not exist until a developer runs `seed-admin.sql`
against their own machine. Real credentials — the database user, the Firebase
key, the media-server secret — live in `application-local.yml`, which is
gitignored and never committed.

The corollary is that `seed-admin.sql` must only ever be pointed at a local
database. Run it anywhere shared and you have created two accounts whose
password is public in this repository.

## Scopes

Two accounts, because the API is multi-tenant:

- **`super_admin`** — platform wide. Creates and lists schools, reads
  cross-tenant analytics. It has no school, so school-scoped routes answer
  `500 MISSING_TENANT_CONTEXT`. That is correct behaviour, not a failure.
- **`school_admin`** — resolved to one school through `school_admins`, which is
  where `TenantResolver` reads the tenant from. Use this one for academic years,
  classes, students, fees and anything else scoped to a school.

## Known gaps

`GET /api/contact/form-token` needs Redis and returns 500 without it, so
`POST /api/contact/submit` cannot be completed either — it answers
`422 The form token field is required.` Both requests are in the collection,
marked, because the 422 still exercises the validation contract.
