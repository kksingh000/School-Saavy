#!/usr/bin/env bash
# =============================================================================
# Local API smoke test — logs in, then exercises a GET and a POST per module.
# =============================================================================
#   1. Start MySQL and the app (profile `local`, port 8000).
#   2. mysql -u root -p schoolsaavy < docs/dev/seed-admin.sql
#   3. bash docs/dev/smoke-test.sh
#
# Every request is printed with its HTTP status so a failure is obvious.
# =============================================================================
set -u
BASE="${BASE:-http://localhost:8000}"
DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"

say() { printf '\n\033[1m== %s\033[0m\n' "$*"; }
req() { # req <method> <path> [json]
  local m="$1" p="$2" body="${3:-}"
  if [ -n "$body" ]; then
    curl -sS -X "$m" "$BASE$p" -H "Authorization: Bearer $TOKEN" \
      -H 'Content-Type: application/json' -d "$body" -w $'\n[HTTP %{http_code}]\n'
  else
    curl -sS -X "$m" "$BASE$p" -H "Authorization: Bearer $TOKEN" -w $'\n[HTTP %{http_code}]\n'
  fi
}

# --- public, no auth ---------------------------------------------------------
say "GET /api/health (public)"
curl -sS "$BASE/api/health" -w $'\n[HTTP %{http_code}]\n'

# --- super admin: platform scope --------------------------------------------
say "POST /api/auth/login  (super_admin)"
TOKEN=$(curl -sS -X POST "$BASE/api/auth/login" -H 'Content-Type: application/json' \
          --data @"$DIR/login.json" | python -c 'import sys,json;print(json.load(sys.stdin)["token"])')
echo "token: ${TOKEN%%|*}|********"

say "GET  /api/auth/me";                 req GET  /api/auth/me
say "GET  /api/super-admin/schools";     req GET  "/api/super-admin/schools?per_page=5"
say "POST /api/super-admin/schools";     req POST /api/super-admin/schools \
  '{"name":"Riverdale Academy","code":"RIV-'"$RANDOM"'","email":"office-'"$RANDOM"'@riverdale.test","phone":"+91-9000000001","address":"5 River Lane","status":"active"}'

# --- school admin: tenant scope ---------------------------------------------
say "POST /api/auth/login  (school_admin)"
TOKEN=$(curl -sS -X POST "$BASE/api/auth/login" -H 'Content-Type: application/json' \
          --data @"$DIR/login-school-admin.json" | python -c 'import sys,json;print(json.load(sys.stdin)["token"])')
echo "token: ${TOKEN%%|*}|********"

say "GET  /api/academic-years";          req GET  "/api/academic-years?per_page=5"
say "GET  /api/academic-years/get-current"; req GET /api/academic-years/get-current
say "POST /api/classes";                 req POST /api/classes \
  '{"name":"Grade '"$((RANDOM % 12 + 1))"'","section":"A","grade_level":5,"capacity":40,"description":"Created by smoke-test","is_active":true}'
say "GET  /api/classes";                 req GET  "/api/classes?per_page=5"
say "GET  /api/classes/simple";          req GET  /api/classes/simple
say "GET  /api/dashboard";               req GET  /api/dashboard

say "POST /api/auth/logout";             req POST /api/auth/logout
