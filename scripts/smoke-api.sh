#!/usr/bin/env bash
set -euo pipefail

BASE_URL="${BASE_URL:-http://localhost:8080/library}"
URL="${BASE_URL%/}/api/v1/health"

echo "GET ${URL}"
BODY="$(curl -fsS --max-time 10 -H 'X-Request-Id: smoke-m0' "${URL}")"
printf '%s\n' "${BODY}"

printf '%s' "${BODY}" | grep -q '"success":true'
printf '%s' "${BODY}" | grep -q '"status":"UP"'

echo "OK: M0 health check passed"
