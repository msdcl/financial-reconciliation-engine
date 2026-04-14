-- Saga orchestrator state. Each row is one saga instance. payload is the immutable
-- input context for the saga; step_results captures the output of each completed step
-- so a recovering orchestrator can rebuild context after a crash.
CREATE TABLE saga_state (
    saga_id         UUID PRIMARY KEY,
    saga_type       VARCHAR(100) NOT NULL,
    current_step    INT NOT NULL DEFAULT 0,
    status          VARCHAR(20) NOT NULL,
    payload         JSONB NOT NULL,
    step_results    JSONB NOT NULL DEFAULT '{}'::jsonb,
    last_error      TEXT,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at      TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_saga_state_status ON saga_state (status) WHERE status IN ('RUNNING', 'COMPENSATING');
CREATE INDEX idx_saga_state_type ON saga_state (saga_type);
