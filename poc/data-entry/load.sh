#!/usr/bin/env bash
# Creates the PoC schema and fills it with generated demo data.
# Usage: poc/data-entry/load.sh [--reset]
# Reads HOST (default http://localhost:$MOLGENIS_HTTP_PORT or :8080), SCHEMA (default "poc intake"),
# ADMIN_USER / ADMIN_PASSWORD (default admin/admin), PATIENTS (200) and SAMPLES (3000).
set -euo pipefail

here="$(cd "$(dirname "$0")" && pwd)"
root="$(cd "$here/../.." && pwd)"
if [[ -f "$root/.env" ]]; then
  port="$(grep -E '^MOLGENIS_HTTP_PORT=' "$root/.env" | cut -d= -f2 || true)"
fi
HOST="${HOST:-http://localhost:${port:-8080}}"
SCHEMA="${SCHEMA:-poc intake}"
ADMIN_USER="${ADMIN_USER:-admin}"
ADMIN_PASSWORD="${ADMIN_PASSWORD:-admin}"
PATIENTS="${PATIENTS:-200}"
SAMPLES="${SAMPLES:-3000}"
schema_path="$(printf '%s' "$SCHEMA" | sed 's/ /%20/g')"

graphql() {
  curl -sS --fail-with-body "$HOST/api/graphql" -H 'Content-Type: application/json' ${TOKEN:+-H "x-molgenis-token: $TOKEN"} -d "$1"
}

TOKEN="$(graphql "{\"query\":\"mutation{signin(email:\\\"$ADMIN_USER\\\",password:\\\"$ADMIN_PASSWORD\\\"){token}}\"}" \
  | tr -d "\n" | sed -E 's/.*"token" *: *"([^"]+)".*/\1/')"

if [[ "${1:-}" == "--reset" ]]; then
  graphql "{\"query\":\"mutation{deleteSchema(id:\\\"$SCHEMA\\\"){message}}\"}" >/dev/null 2>&1 || true
fi
graphql "{\"query\":\"mutation{createSchema(name:\\\"$SCHEMA\\\"){message}}\"}" >/dev/null 2>&1 || true

work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
cp "$here/model/"*.csv "$work/"

awk -v n="$PATIENTS" 'BEGIN {
  srand(42); print "id,name,birth date,sex,pregnant,weeks,uses medication"
  split("female,male,other", sexes, ",")
  for (i = 1; i <= n; i++) {
    sex = sexes[1 + int(rand() * 3)]
    pregnant = ""; weeks = ""
    if (sex == "female" && rand() < 0.2) { pregnant = "true"; weeks = 1 + int(rand() * 40) }
    printf "P%04d,Patient %d,%d-%02d-%02d,%s,%s,%s,%s\n", i, i, 1940 + int(rand() * 80), 1 + int(rand() * 12), 1 + int(rand() * 28), sex, pregnant, weeks, (i % 3 == 0) ? "true" : "false"
  }
}' > "$work/Patient.csv"

awk -v n="$PATIENTS" 'BEGIN {
  print "patient,name,dose"
  for (i = 3; i <= n; i += 3) printf "P%04d,paracetamol,500 mg\n", i
}' > "$work/Medication.csv"

awk -v n="$SAMPLES" -v p="$PATIENTS" 'BEGIN {
  srand(7); print "id,patient,type,volume,collected on,remarks"
  split("blood,urine,tissue", types, ",")
  for (i = 1; i <= n; i++)
    printf "S%05d,P%04d,%s,%.1f,2026-%02d-%02d,\n", i, 1 + int(rand() * p), types[1 + int(rand() * 3)], 0.5 + rand() * 20, 1 + int(rand() * 11), 1 + int(rand() * 28)
}' > "$work/Sample.csv"

(cd "$work" && zip -q data.zip ./*.csv)
curl -sS --fail-with-body "$HOST/$schema_path/api/zip" -H "x-molgenis-token: $TOKEN" -F "file=@$work/data.zip" >/dev/null
echo "Loaded schema '$SCHEMA' on $HOST: $PATIENTS patients, $SAMPLES samples."
