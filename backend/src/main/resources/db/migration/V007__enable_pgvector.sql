-- Enable pgvector extension so the ai-agent service can use it in the same database.
-- The extension tables themselves are managed by the Python service on startup.
CREATE EXTENSION IF NOT EXISTS vector;
