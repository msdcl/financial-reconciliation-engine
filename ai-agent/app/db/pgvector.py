import asyncpg
import structlog

from app.config import settings

log = structlog.get_logger()

_pool: asyncpg.Pool | None = None


async def get_pool() -> asyncpg.Pool:
    global _pool
    if _pool is None:
        _pool = await asyncpg.create_pool(
            host=settings.db_host,
            port=settings.db_port,
            database=settings.db_name,
            user=settings.db_user,
            password=settings.db_password,
            min_size=2,
            max_size=10,
        )
    return _pool


async def init_db() -> None:
    pool = await get_pool()
    async with pool.acquire() as conn:
        await conn.execute("CREATE EXTENSION IF NOT EXISTS vector")
        await conn.execute("""
            CREATE TABLE IF NOT EXISTS ai_classifications (
                id               UUID PRIMARY KEY DEFAULT gen_random_uuid(),
                discrepancy_id   UUID NOT NULL,
                run_id           UUID,
                discrepancy_type TEXT NOT NULL,
                root_cause       TEXT NOT NULL,
                confidence       FLOAT NOT NULL,
                reasoning        TEXT NOT NULL,
                suggested_action TEXT NOT NULL,
                similar_cases_used INT DEFAULT 0,
                used_llm         BOOLEAN DEFAULT TRUE,
                cost_usd         FLOAT DEFAULT 0.0,
                created_at       TIMESTAMPTZ DEFAULT NOW()
            )
        """)
        await conn.execute("""
            CREATE TABLE IF NOT EXISTS ai_feedback (
                id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
                classification_id   UUID NOT NULL REFERENCES ai_classifications(id),
                decision            TEXT NOT NULL,
                operator_notes      TEXT,
                correct_root_cause  TEXT,
                correct_action      TEXT,
                embedding           vector(1536),
                created_at          TIMESTAMPTZ DEFAULT NOW()
            )
        """)
        await conn.execute("""
            CREATE TABLE IF NOT EXISTS ai_business_rules (
                id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
                title       TEXT NOT NULL,
                content     TEXT NOT NULL,
                category    TEXT NOT NULL,
                embedding   vector(1536),
                created_at  TIMESTAMPTZ DEFAULT NOW()
            )
        """)
        await conn.execute("""
            CREATE TABLE IF NOT EXISTS ai_cost_tracking (
                id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
                classification_id UUID REFERENCES ai_classifications(id),
                prompt_tokens   INT DEFAULT 0,
                completion_tokens INT DEFAULT 0,
                total_tokens    INT DEFAULT 0,
                cost_usd        FLOAT DEFAULT 0.0,
                model           TEXT,
                created_at      TIMESTAMPTZ DEFAULT NOW()
            )
        """)
        # Index for similarity search on feedback embeddings
        await conn.execute("""
            CREATE INDEX IF NOT EXISTS ai_feedback_embedding_idx
            ON ai_feedback USING ivfflat (embedding vector_cosine_ops)
            WITH (lists = 20)
        """)
        await conn.execute("""
            CREATE INDEX IF NOT EXISTS ai_rules_embedding_idx
            ON ai_business_rules USING ivfflat (embedding vector_cosine_ops)
            WITH (lists = 10)
        """)
    log.info("db_initialized")
