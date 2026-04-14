-- External bank statements ingested via CSV upload or MockBankApiClient.
-- One row per line item from the bank's statement file.
CREATE TABLE external_statements (
    statement_id    UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    bank_code       VARCHAR(20) NOT NULL,
    account_ref     VARCHAR(255) NOT NULL,        -- bank's identifier for the account (may differ from internal account_id)
    external_ref    VARCHAR(255) NOT NULL,        -- bank's transaction reference
    amount          NUMERIC(19, 4) NOT NULL,      -- positive = credit, negative = debit
    currency        CHAR(3) NOT NULL,
    description     VARCHAR(500),
    posted_at       TIMESTAMPTZ NOT NULL,
    matched         BOOLEAN NOT NULL DEFAULT FALSE,
    matched_txn_id  UUID,
    ingested_at     TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_external_statements_account ON external_statements (account_ref, posted_at);
CREATE INDEX idx_external_statements_unmatched ON external_statements (matched) WHERE matched = FALSE;
CREATE UNIQUE INDEX idx_external_statements_bank_ref ON external_statements (bank_code, external_ref);

-- One row per reconciliation execution.
CREATE TABLE reconciliation_runs (
    run_id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    status              VARCHAR(20) NOT NULL,     -- RUNNING, COMPLETED, FAILED
    period_start        TIMESTAMPTZ NOT NULL,
    period_end          TIMESTAMPTZ NOT NULL,
    internal_count      INT NOT NULL DEFAULT 0,
    external_count      INT NOT NULL DEFAULT 0,
    matched_count       INT NOT NULL DEFAULT 0,
    discrepancy_count   INT NOT NULL DEFAULT 0,
    started_at          TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    completed_at        TIMESTAMPTZ,
    error_message       TEXT
);

CREATE INDEX idx_reconciliation_runs_status ON reconciliation_runs (status);
CREATE INDEX idx_reconciliation_runs_period ON reconciliation_runs (period_start, period_end);

-- Detected discrepancies. type encodes WHAT is wrong; status encodes the resolution lifecycle.
CREATE TABLE discrepancies (
    discrepancy_id  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    run_id          UUID NOT NULL REFERENCES reconciliation_runs(run_id),
    type            VARCHAR(30) NOT NULL,         -- MISSING_INTERNAL, MISSING_EXTERNAL, AMOUNT_MISMATCH, DATE_MISMATCH, DUPLICATE
    status          VARCHAR(20) NOT NULL DEFAULT 'OPEN',  -- OPEN, INVESTIGATING, RESOLVED
    account_id      VARCHAR(255),
    internal_txn_id UUID,
    external_stmt_id UUID,
    amount_diff     NUMERIC(19, 4),
    details         JSONB NOT NULL,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    resolved_at     TIMESTAMPTZ,
    resolved_by     VARCHAR(255)
);

CREATE INDEX idx_discrepancies_run ON discrepancies (run_id);
CREATE INDEX idx_discrepancies_status ON discrepancies (status);
CREATE INDEX idx_discrepancies_type ON discrepancies (type);
