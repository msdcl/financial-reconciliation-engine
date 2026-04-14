-- Stores responses to POST/PUT requests keyed by the client-provided
-- Idempotency-Key header. A second request with the same key returns the
-- cached response instead of re-running the command. Used to make the
-- account/transfer/reconciliation endpoints safe under client retries.
CREATE TABLE idempotency_keys (
    key             VARCHAR(255) PRIMARY KEY,
    request_method  VARCHAR(10) NOT NULL,
    request_path    VARCHAR(500) NOT NULL,
    response_status INT NOT NULL,
    response_body   JSONB NOT NULL,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    expires_at      TIMESTAMPTZ NOT NULL
);

CREATE INDEX idx_idempotency_keys_expires ON idempotency_keys (expires_at);
