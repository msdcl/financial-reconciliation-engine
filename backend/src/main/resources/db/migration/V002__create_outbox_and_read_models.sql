-- Add a global monotonic sequence to the event store for cross-aggregate ordering
-- (used by ProjectionRebuilder and the all-events query path).
ALTER TABLE event_store ADD COLUMN sequence_no BIGSERIAL;
CREATE UNIQUE INDEX idx_event_store_sequence ON event_store (sequence_no);

-- Outbox: transactional messaging buffer. Written in same tx as event_store,
-- polled by OutboxPollingPublisher and forwarded to Kafka.
CREATE TABLE outbox (
    id              BIGSERIAL PRIMARY KEY,
    aggregate_id    VARCHAR(255) NOT NULL,
    aggregate_type  VARCHAR(100) NOT NULL,
    event_type      VARCHAR(100) NOT NULL,
    payload         JSONB NOT NULL,
    version         BIGINT NOT NULL,
    published       BOOLEAN NOT NULL DEFAULT FALSE,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    published_at    TIMESTAMPTZ
);

CREATE INDEX idx_outbox_unpublished ON outbox (id) WHERE published = FALSE;
CREATE INDEX idx_outbox_aggregate ON outbox (aggregate_id, version);

-- Read model: current account balance (CQRS query side)
CREATE TABLE account_balances (
    account_id          VARCHAR(255) PRIMARY KEY,
    owner_id            VARCHAR(255) NOT NULL,
    owner_name          VARCHAR(255) NOT NULL,
    balance             NUMERIC(19, 4) NOT NULL,
    currency            CHAR(3) NOT NULL,
    status              VARCHAR(20) NOT NULL,
    last_event_version  BIGINT NOT NULL,
    updated_at          TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_account_balances_owner ON account_balances (owner_id);

-- Read model: per-transaction history with running balance
CREATE TABLE transaction_history (
    transaction_id      UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    account_id          VARCHAR(255) NOT NULL,
    event_version       BIGINT NOT NULL,
    transaction_type    VARCHAR(30) NOT NULL,
    amount              NUMERIC(19, 4) NOT NULL,
    currency            CHAR(3) NOT NULL,
    running_balance     NUMERIC(19, 4) NOT NULL,
    description         VARCHAR(500),
    idempotency_key     VARCHAR(255),
    occurred_at         TIMESTAMPTZ NOT NULL,

    CONSTRAINT uq_transaction_history_version UNIQUE (account_id, event_version)
);

CREATE INDEX idx_transaction_history_account ON transaction_history (account_id, occurred_at DESC);
CREATE INDEX idx_transaction_history_idempotency ON transaction_history (idempotency_key) WHERE idempotency_key IS NOT NULL;
