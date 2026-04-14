#!/usr/bin/env bash
#
# Injects egress latency into a single reconciliation-engine pod using `tc`.
# The pod must have NET_ADMIN (or you can run this as a privileged chaos job).
#
# Usage: ./net-latency.sh <namespace> <latency> <duration-seconds>
# Example: ./net-latency.sh reconciliation 200ms 60

set -euo pipefail

NAMESPACE="${1:-reconciliation}"
LATENCY="${2:-200ms}"
DURATION="${3:-60}"
LABEL="app.kubernetes.io/name=reconciliation-engine"

pod=$(kubectl -n "$NAMESPACE" get pods -l "$LABEL" \
      --field-selector=status.phase=Running -o name | head -n 1)
if [[ -z "$pod" ]]; then
  echo "✗ No running pods found"; exit 1
fi

echo "▶ Injecting ${LATENCY} egress latency into ${pod} for ${DURATION}s"
echo "  Watch: Grafana → Service Health p99 on this pod should spike,"
echo "  then readiness probes should remove it from rotation."

kubectl -n "$NAMESPACE" exec "$pod" -- sh -c "
  tc qdisc add dev eth0 root netem delay ${LATENCY}
  sleep ${DURATION}
  tc qdisc del dev eth0 root netem
" || {
  echo "✗ tc failed. Your pod likely doesn't have NET_ADMIN."
  echo "  Use chaos-mesh NetworkChaos or run a privileged chaos daemonset."
  exit 1
}

echo "✓ Latency injection cleared on ${pod}"
