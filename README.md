# Real-Time Financial Reconciliation Engine

A portfolio-grade distributed system that ingests financial events, projects them into
read-optimized views, orchestrates multi-step workflows as sagas, and reconciles
internal activity against external bank statements — with a React dashboard for
real-time visibility.

Built to demonstrate deep distributed-systems craft (event sourcing, CQRS, outbox,
Kafka Streams, sagas, temporal queries, idempotency) in a domain that fintech teams
actually care about.

---

## Why this project

Most reconciliation demos are a CSV diff wrapped in a cron job. This one is a
production-shaped slice:

- **Event-sourced ledger** with optimistic concurrency and snapshots
- **Outbox → Kafka → read model** with exactly-once stream processing
- **Saga orchestrator** that debits, credits, and compensates on failure
- **Temporal queries** that replay events to answer "what was this account at 3pm?"
- **Idempotent command API** keyed by `Idempotency-Key` header
- **Live reconciliation** against uploaded bank statements, classifying
  MISSING_INTERNAL / MISSING_EXTERNAL / AMOUNT_MISMATCH / DUPLICATE
- **React dashboard** with JWT auth, a STOMP live feed, and a time-travel slider

---

## Architecture

```
                ┌─────────────────────────────────────────────────────────┐
                │                       Frontend (Vite)                  │
                │    React + TS · React Query · STOMP over WebSocket     │
                └─────────┬──────────────────────────────────┬────────────┘
                          │ REST + JWT                       │ /ws/topic/transactions
                          ▼                                  │
┌──────────────────────────────────────────────────────────┐ │
│                    Spring Boot backend                   │ │
│                                                          │ │
│  AuthController ─┐                                       │ │
│                  │                                       │ │
│  AccountCtrl ─┐  │   AccountCommandService               │ │
│  TransferCtrl─┤  │         │                             │ │
│  ReconCtrl ───┤  │         ▼                             │ │
│               │  │   Account aggregate  ──▶ EventStore   │ │
│               │  │                            (JDBC)     │ │
│               │  │                                │      │ │
│               │  │                 ┌──────────────┘      │ │
│               │  │                 ▼                     │ │
│               │  │             Outbox table              │ │
│               │  │                 │                     │ │
│               │  │   OutboxPollingPublisher (100ms)      │ │
│               │  │                 │                     │ │
│               │  │                 ▼                     │ │
│               │  │          Kafka (transaction-events)   │ │
│               │  │                 │                     │ │
│               │  │  ┌──────────────┼─────────────┐       │ │
│               │  │  ▼              ▼             ▼       │ │
│               │  │ ReadModel   KafkaStreams  TransactionEventBroadcaster
│               │  │ Projector   Topology      (WS fanout) ─────────────────┘
│               │  │   │             │
│               │  │   ▼             ▼
│               │  │ Postgres    State stores
│               │  │ account_balances,     (interactive queries)
│               │  │ transaction_history
│               │  │        │
│               │  └────────┴─── SagaOrchestrator (transfer saga: debit → credit → notify)
│               │                         │
│               └─────────────────────────┴──────▶ ReconciliationEngine
│                                                    │
│                                                    ▼
│                                              Matching strategies
│                                              Discrepancies
│                                              (MISSING_INTERNAL,
│                                               AMOUNT_MISMATCH,
│                                               DUPLICATE, …)
└──────────────────────────────────────────────────────────┘

       Infrastructure (docker compose): Postgres · Redis · Kafka · Zookeeper
```

### Key design decisions

| Decision | Rationale |
| --- | --- |
| JdbcTemplate for event store | JPA's change tracking fights append-only semantics; we want raw INSERTs. |
| Polling outbox (100ms) over CDC | Simpler to reason about; Debezium is a Layer 2 swap-in. |
| Outbox + read-model updates share the command transaction | The event and its publish intent commit or rollback together. |
| Snapshots every N events | Bounds replay cost; `TemporalQueryService` picks the nearest snapshot before `t`. |
| Saga orchestrator (not choreography) | Explicit control flow, clearer compensation, easier debugging. |
| Redis as cache, not source of truth | Cache is warmed from Postgres and falls back on failure. |
| Exactly-once on Kafka Streams (`exactly_once_v2`) | Idempotent writes to state stores under broker retries. |

---

## Quickstart

```bash
# 1. Start infra
docker compose up -d

# 2. Boot the backend (seeds demo data on first run)
cd backend
APP_DEMO_SEED_ON_START=true ./gradlew bootRun

# 3. In another terminal, boot the frontend
cd frontend
npm install
npm run dev   # http://localhost:5173
```

Then sign in with the seeded credentials:

```
username: demo
password: demo123
```

The demo seeder opens three accounts (Alice, Bob, Carol), funds them, runs a
transfer saga, and drops two bank statements so reconciliation has data to match.

### Running tests

```bash
# Backend: unit + Testcontainers integration tests
cd backend && ./gradlew test

# Frontend: typecheck + build
cd frontend && npx tsc -b --noEmit && npm run build
```

---

## API surface

Every `/api/**` call requires a `Bearer` token from `/api/auth/login`.

| Method | Path | Purpose |
| --- | --- | --- |
| POST | `/api/auth/login` | Exchange username/password for a JWT |
| GET | `/api/auth/me` | Current user from token claims |
| GET | `/api/accounts` | List account balances (read model) |
| POST | `/api/accounts` | Open a new account |
| GET | `/api/accounts/{id}` | Balance + version for an account |
| POST | `/api/accounts/{id}/deposit` | Deposit (supports `Idempotency-Key`) |
| POST | `/api/accounts/{id}/withdraw` | Withdraw (supports `Idempotency-Key`) |
| GET | `/api/accounts/{id}/transactions` | Paginated history |
| GET | `/api/accounts/{id}/state?at=ISO` | Temporal query — state as of a past instant |
| POST | `/api/transfers` | Start a transfer saga |
| POST | `/api/reconciliation/statements/upload` | Upload a bank statement CSV |
| POST | `/api/reconciliation/run` | Reconcile a date range |
| GET | `/api/reconciliation/runs` | Recent runs |
| GET | `/api/reconciliation/runs/{id}` | Run summary |
| GET | `/api/reconciliation/runs/{id}/discrepancies` | Classified discrepancies for a run |
| GET | `/api/streams/balances/{id}` | Interactive query against Kafka Streams state store |

WebSocket: `/ws` (STOMP). Subscribe to `/topic/transactions` for the live feed.

### Example: open, deposit, reconcile

```bash
TOKEN=$(curl -s -X POST http://localhost:8080/api/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"username":"demo","password":"demo123"}' | jq -r .token)

ACCT=$(curl -s -X POST http://localhost:8080/api/accounts \
  -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -d '{"ownerId":"u-001","ownerName":"Ada","currency":"USD"}' | jq -r .accountId)

curl -s -X POST "http://localhost:8080/api/accounts/$ACCT/deposit" \
  -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -H "Idempotency-Key: $(uuidgen)" \
  -d '{"amount":"1000.00","description":"seed"}'

curl -s "http://localhost:8080/api/accounts/$ACCT" \
  -H "Authorization: Bearer $TOKEN" | jq
```

---

## Observability (Layer 2)

Metrics, traces, and logs flow into a self-contained stack you can bring up
alongside the backend with a single Docker Compose profile.

```bash
# 1. Infra + observability stack (Prometheus, Grafana, Tempo, Loki, OTel Collector)
docker compose --profile core --profile streaming --profile observability up -d

# 2. Boot the backend — Prometheus scrapes it at host.docker.internal:8080
cd backend && APP_DEMO_SEED_ON_START=true ./gradlew bootRun
```

Then open:

| URL | What |
| --- | --- |
| `http://localhost:3000` | Grafana (admin/admin; anonymous viewer also enabled) |
| `http://localhost:9090` | Prometheus |
| `http://localhost:3200` | Tempo HTTP API |
| `http://localhost:3100` | Loki HTTP API |
| `http://localhost:8080/actuator/prometheus` | App scrape endpoint |

**Pre-provisioned Grafana dashboards** (folder `Reconciliation Engine`):

- **Business Metrics** — account/deposit/withdrawal throughput; saga lifecycle
  (started/completed/compensated/failed); saga p50/p95/p99 duration; reconciliation
  runs + outcomes + duration; compensation-rate stat with thresholds.
- **Service Health** — request rate, 5xx ratio, p50/p95/p99 HTTP latency per URI,
  requests by status, JVM heap vs non-heap, GC pause time, up/down stat.
- **Kafka & Database** — consumer records + lag per topic, producer send rate
  + latency, HikariCP pool usage, connection acquisition p99.

**Business metrics** (defined in `BusinessMetrics.java`):

- `recon_accounts_opened_total`
- `recon_deposits_total` · `recon_withdrawals_total`
- `recon_sagas_{started,completed,compensated,failed}_total`
- `recon_sagas_started_by_type_total{type="TRANSFER"}` (tagged variant)
- `recon_saga_duration_seconds` (p50/p95/p99 histogram)
- `recon_reconciliation_{runs,matched,discrepancies}_total`
- `recon_reconciliation_duration_seconds`

**Tracing.** The Dockerfile bakes in the OpenTelemetry Java agent
(`opentelemetry-javaagent.jar`) and exports OTLP/gRPC to
`http://otel-collector:4317` by default. The collector fans out to Tempo
(traces) and Loki (logs). Metrics stay on the Prometheus scrape path to
avoid double-counting. Sampling is 100% locally; prod defaults to 10% via
`OTEL_TRACES_SAMPLER_ARG=0.1` in Helm values.

**Structured logging.** Setting `LOG_FORMAT=ecs` makes Spring Boot emit
ECS-JSON on stdout so Loki's `json` parser indexes fields cleanly. This is
the default in `ops/k8s/10-configmap.yaml` and `ops/helm/.../values.yaml`.

**SLO-based alerts** (`ops/observability/alerts.yml` + Helm `PrometheusRule`):

| Alert | Trigger |
| --- | --- |
| `HttpErrorBudgetBurnFast` | 5xx rate > 1% over 5m |
| `HttpLatencyP99High` | p99 HTTP latency > 500ms over 5m |
| `SagaCompensationRateHigh` | compensation / started > 5% over 10m |
| `SagaFailuresDetected` | any saga failures in 5m |
| `SagaDurationP95High` | p95 saga duration > 2s over 10m |
| `ReconciliationDiscrepancyRateHigh` | discrepancies > 15% of matches over 30m |
| `JvmHeapUsageHigh` | heap utilisation > 85% for 10m |
| `ReconciliationEngineDown` | target scrape fails for 1m |

---

## Deployment (Layer 2)

### Docker image

```bash
# Multi-stage build: gradle → JRE 21 + OpenTelemetry Java agent
docker build -t ghcr.io/msdcl/reconciliation-engine:dev backend
```

Runs as non-root (`uid 10001`), read-only root filesystem in K8s,
HTTP `HEALTHCHECK` against `/actuator/health`. CI builds and pushes to GHCR
on every push to `main` (see `.github/workflows/ci.yml`).

### Plain Kubernetes

```bash
kubectl apply -f ops/k8s/
```

Deploys: `Namespace`, `ConfigMap`, `Secret`, `ServiceAccount`, `Deployment`
(3 replicas, readiness/liveness/startup probes, rolling update with
`maxUnavailable=0`, `preStop: sleep 10`, `terminationGracePeriodSeconds: 45`),
`Service`, `HPA` (3→12 on CPU/memory), `PodDisruptionBudget` (minAvailable=2),
`NetworkPolicy`, and an optional `ServiceMonitor` + `PrometheusRule`
(requires kube-prometheus-stack).

### Helm chart

```bash
helm install recon ops/helm/reconciliation-engine \
  --namespace reconciliation --create-namespace \
  --set image.tag=latest \
  --set serviceMonitor.enabled=true \
  --set prometheusRule.enabled=true \
  --set ingress.enabled=true
```

Common overrides: `image.tag`, `replicaCount` (when `autoscaling.enabled=false`),
`config.db.host` / `config.kafka.bootstrapServers`, `resources`, `ingress.hosts`,
`otel.endpoint`, `secrets.dbPassword`, `secrets.jwtSecret`.

### Chaos experiments

Scripts under `ops/chaos/`:

```bash
# Generate baseline traffic
./ops/chaos/load-generator.sh http://localhost:8080 120

# Kill a random backend pod every 30s, 10 times
./ops/chaos/pod-killer.sh reconciliation 30 10
```

Expected result on the Service Health dashboard: zero 5xx, p99 flat, HPA
stays at `minReplicas`. `PodDisruptionBudget` keeps 2 replicas healthy
throughout.

---

## Project layout

```
backend/
  src/main/java/com/reconciliation/engine/
    auth/            JWT, Spring Security, seeded demo user
    api/             REST controllers + DTOs
    api/command/     AccountCommandService
    api/ws/          WebSocket config + Kafka → STOMP broadcaster
    domain/model/    Account aggregate, Money value object, sealed events
    eventsourcing/   PostgresEventStore, SnapshotStore, TemporalQueryService
    outbox/          OutboxPollingPublisher
    readmodel/       AccountBalance + TransactionHistory projections
    messaging/       Kafka topic config + ReadModelProjectionConsumer
    streams/         TransactionStreamTopology + StreamsQueryController
    saga/            Generic orchestrator, state repo, recovery, transfer saga
    reconciliation/  Matching strategies, engine, CSV parser
    idempotency/     IdempotencyInterceptor
    observability/   BusinessMetrics (Micrometer)
    demo/            DemoDataSeeder (opt-in via APP_DEMO_SEED_ON_START)

frontend/
  src/
    components/      UI primitives (shadcn-style), AppLayout, LiveFeed, ThemeToggle
    pages/           Login, Dashboard, Accounts, AccountDetail, Transfers, Reconciliation
    stores/          authStore, themeStore, liveFeedStore (zustand)
    lib/             api client, queries, types, STOMP live-feed hook

ops/
  observability/     OTel Collector / Prometheus / Tempo / Loki configs
    grafana/
      provisioning/  Datasources + dashboard provider YAML
      dashboards/    Business Metrics · Service Health · Kafka & Database
    alerts.yml       SLO-based Prometheus alert rules
  k8s/               Plain manifests (Namespace, Deploy, SVC, HPA, PDB, NetPol, ServiceMonitor)
  helm/              reconciliation-engine/ — parameterized chart
  chaos/             pod-killer.sh · net-latency.sh · load-generator.sh

ai-agent/
  app/
    agent/           LangGraph graph, LangChain tools, rule-based fallback classifier, prompts
    api/             FastAPI routes (analyze, feedback, stats, admin)
    db/              pgvector async pool, table init, similarity search helpers
    models/          Pydantic schemas (DiscrepancyInput, ClassificationResult, FeedbackRequest…)
    services/        Kafka consumer, classification service, embeddings, guardrails
  Dockerfile
  requirements.txt
```

---

## Layer 3: AI-Powered Anomaly Detection & Auto-Classification

An intelligent Python/FastAPI microservice layered on top of the reconciliation engine.

### What it does

- **Kafka consumer** — subscribes to `reconciliation-events` and auto-triggers classification
  for every `DISCREPANCY_CREATED` event
- **LangGraph agent** — multi-step graph: context preparation → LLM with tools → structured output
- **Agent tools** — can call the Java backend to fetch account info, recent transactions,
  temporal account state, and full run context before deciding
- **RAG retrieval** — finds similar resolved cases and relevant business rules via pgvector
  cosine similarity before constructing the LLM prompt
- **Confidence scores** — each classification includes `root_cause`, `confidence` (0–1),
  `reasoning`, and a `suggested_action`
- **Feedback loop** — operators accept/reject suggestions via REST; feedback is embedded and
  stored in pgvector so future similar discrepancies benefit from past decisions
- **Rule-based fallback** — deterministic classifier activates when LLM is unavailable,
  rate-limited, or the confidence is insufficient; never blocks reconciliation
- **Guardrails** — Redis sliding-window rate limiter (global + per-account), monthly cost budget
  enforced via Redis, per-request token/cost tracking in Postgres

### Quickstart (with OpenAI key)

```bash
# 1. Start core infra + Kafka
docker compose --profile core --profile streaming up -d

# 2. Start AI agent (builds the Python image on first run)
AI_AGENT_OPENAI_API_KEY=sk-... docker compose --profile ai up -d

# 3. Seed business rules into pgvector
curl -X POST http://localhost:8090/api/ai/admin/seed-rules

# 4. Start backend with AI agent wired in
APP_AI_AGENT_ENABLED=true APP_AI_AGENT_BASE_URL=http://localhost:8090 \
  APP_DEMO_SEED_ON_START=true ./gradlew bootRun
```

After running a reconciliation, classifications appear automatically:

```bash
# List all classifications
curl http://localhost:8090/api/ai/classifications

# Agent stats (accuracy, cost, throughput)
curl http://localhost:8090/api/ai/stats

# Submit operator feedback
curl -X POST http://localhost:8090/api/ai/feedback \
  -H 'Content-Type: application/json' \
  -d '{
    "classification_id": "<uuid>",
    "decision": "ACCEPTED"
  }'
```

### AI Agent API

| Method | Path | Purpose |
| --- | --- | --- |
| POST | `/api/ai/analyze` | Classify one or more discrepancies |
| GET | `/api/ai/classifications` | List recent classifications |
| GET | `/api/ai/classifications/{discrepancy_id}` | Get classification for a discrepancy |
| POST | `/api/ai/feedback` | Submit operator accept/reject feedback |
| GET | `/api/ai/stats` | Accuracy, cost, throughput stats |
| POST | `/api/ai/admin/seed-rules` | Seed business rules knowledge base |
| GET | `/health` | Agent health check |

### Root Cause taxonomy

`TIMING_DELAY` · `ROUNDING_ERROR` · `DUPLICATE_SUBMISSION` · `MISSING_COUNTERPART` ·
`CURRENCY_CONVERSION` · `PARTIAL_PAYMENT` · `BANK_PROCESSING_ERROR` · `SYSTEM_ERROR` ·
`FRAUD_SUSPECTED` · `MANUAL_ENTRY_ERROR` · `UNKNOWN`

### Resolution Actions

`AUTO_RESOLVE` · `WAIT_FOR_SETTLEMENT` · `REQUEST_BANK_CONFIRMATION` · `MANUAL_REVIEW` ·
`FLAG_FOR_INVESTIGATION` · `CREATE_ADJUSTMENT` · `ESCALATE`

---

## Roadmap

- **Layer 2** ✓ — Dockerfile with OTel Java agent, OTel Collector + Prometheus
  + Tempo + Loki + Grafana compose profile, pre-provisioned dashboards,
  SLO-based alerts, K8s manifests + Helm chart, CI image build, chaos scripts.
- **Layer 3** ✓ — LangGraph agent with RAG tools, pgvector feedback loop, Redis guardrails,
  Kafka consumer auto-classification, rule-based fallback, cost tracking.
