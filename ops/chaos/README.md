# Chaos experiments

Small, reproducible chaos runs you can do on a live cluster (or `kind`) to
demonstrate that the reconciliation engine stays available and that SLO alerts
fire on the Grafana dashboards.

Every script is idempotent and safe to Ctrl-C — no background state.

## Prerequisites

- `kubectl` pointed at the right context
- The reconciliation engine deployed via `ops/helm/reconciliation-engine`
- At least 3 replicas (default) and a PodDisruptionBudget allowing 1 eviction
- A load generator (`hey`, `wrk`, `vegeta`, or the `load-generator.sh` script here)

## Experiments

### 1. Random pod kill

```bash
./pod-killer.sh reconciliation 30 10
```

Deletes one random backend pod every 30s, 10 times. Watch:

- Grafana **Service Health** dashboard — expect zero 5xx thanks to
  rolling updates + graceful shutdown (`terminationGracePeriodSeconds: 45`,
  `preStop: sleep 10`)
- HPA should not scale — replicas stay at 3

### 2. Network latency injection

Uses `tc` on a specific pod to add 200ms latency to its egress traffic.
Requires pods with `NET_ADMIN` or a chaos operator (chaos-mesh/litmus).

```bash
./net-latency.sh reconciliation 200ms 60
```

Adds 200ms latency for 60 seconds to the first backend pod. Watch:

- **Service Health** p99 latency should stay under 500ms (readiness probe
  kicks the slow pod out of rotation)
- Alert `HttpLatencyP99High` should NOT fire thanks to rebalancing

### 3. Load generator (baseline traffic)

```bash
./load-generator.sh http://localhost:8080 30s
```

Fires `accounts`, `deposits`, `withdrawals`, and `transfers` at ~20 rps. Use
alongside the experiments above to generate enough traffic for the histograms
to populate.

## Production chaos

Prefer `chaos-mesh` or `litmus` in real clusters — they declaratively
model experiments as CRDs and have kill-switch semantics. The scripts
here are fine for local demos and interview walkthroughs.
