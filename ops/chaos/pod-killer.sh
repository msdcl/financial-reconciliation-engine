#!/usr/bin/env bash
#
# Kills a random reconciliation-engine pod every INTERVAL seconds,
# ITERATIONS times. Use alongside load-generator.sh to confirm the
# service stays available (expect zero 5xx thanks to rolling restart
# + graceful shutdown).
#
# Usage: ./pod-killer.sh <namespace> <interval-seconds> <iterations>
# Example: ./pod-killer.sh reconciliation 30 10

set -euo pipefail

NAMESPACE="${1:-reconciliation}"
INTERVAL="${2:-30}"
ITERATIONS="${3:-10}"
LABEL="app.kubernetes.io/name=reconciliation-engine"

echo "▶ Chaos: killing random pods in ns=${NAMESPACE} every ${INTERVAL}s × ${ITERATIONS}"
echo "  (Ctrl-C to abort — the PDB keeps minAvailable=2, so quorum is preserved.)"

trap 'echo; echo "↺ Aborted."; exit 130' INT

for i in $(seq 1 "$ITERATIONS"); do
  pod=$(kubectl -n "$NAMESPACE" get pods -l "$LABEL" \
        --field-selector=status.phase=Running -o name | shuf -n 1)
  if [[ -z "$pod" ]]; then
    echo "  [${i}/${ITERATIONS}] no running pods yet, waiting..."
  else
    echo "  [${i}/${ITERATIONS}] kubectl delete $pod"
    kubectl -n "$NAMESPACE" delete "$pod" --grace-period=30 >/dev/null
  fi
  [[ $i -lt $ITERATIONS ]] && sleep "$INTERVAL"
done

echo "✓ Done. Check Grafana → Service Health: 5xx rate should be 0, p99 unaffected."
