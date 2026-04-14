#!/usr/bin/env bash
#
# Minimal load generator. Authenticates once, then fires mixed
# traffic (accounts, deposits, withdrawals, transfers) for DURATION
# using curl in a loop. Intended for local demos — for real load
# tests, use `hey`, `wrk`, or `vegeta`.
#
# Usage: ./load-generator.sh <base-url> <duration-seconds>
# Example: ./load-generator.sh http://localhost:8080 60

set -euo pipefail

BASE_URL="${1:-http://localhost:8080}"
DURATION="${2:-60}"

TOKEN=$(curl -fsS -X POST "${BASE_URL}/api/auth/login" \
  -H 'Content-Type: application/json' \
  -d '{"username":"demo","password":"demo123"}' | \
  python3 -c 'import sys,json;print(json.load(sys.stdin)["token"])')

AUTH="Authorization: Bearer ${TOKEN}"
echo "▶ Authenticated. Load-testing ${BASE_URL} for ${DURATION}s..."

end=$(( $(date +%s) + DURATION ))
count=0
while [[ $(date +%s) -lt $end ]]; do
  acct=$(curl -fsS -X POST "${BASE_URL}/api/accounts" \
    -H "$AUTH" -H 'Content-Type: application/json' \
    -d '{"ownerId":"u-load","ownerName":"Load","currency":"USD"}' | \
    python3 -c 'import sys,json;print(json.load(sys.stdin)["accountId"])' 2>/dev/null || true)

  if [[ -n "${acct:-}" ]]; then
    curl -fsS -X POST "${BASE_URL}/api/accounts/${acct}/deposit" \
      -H "$AUTH" -H 'Content-Type: application/json' \
      -H "Idempotency-Key: $(uuidgen)" \
      -d '{"amount":"100.00","description":"load"}' >/dev/null || true

    curl -fsS -X POST "${BASE_URL}/api/accounts/${acct}/withdraw" \
      -H "$AUTH" -H 'Content-Type: application/json' \
      -H "Idempotency-Key: $(uuidgen)" \
      -d '{"amount":"25.00","description":"load"}' >/dev/null || true
  fi

  count=$((count + 1))
  [[ $((count % 10)) -eq 0 ]] && echo "  ${count} cycles..."
done

echo "✓ Done. ${count} cycles. Check Grafana → Business Metrics & Service Health."
