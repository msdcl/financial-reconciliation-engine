"""
Embedding generation + pgvector similarity search helpers.
"""
from typing import Any

import asyncpg
import structlog
from openai import AsyncOpenAI

from app.config import settings
from app.db.pgvector import get_pool

log = structlog.get_logger()

_openai: AsyncOpenAI | None = None


def _client() -> AsyncOpenAI:
    global _openai
    if _openai is None:
        _openai = AsyncOpenAI(api_key=settings.openai_api_key)
    return _openai


async def embed(text: str) -> list[float]:
    response = await _client().embeddings.create(
        input=text,
        model=settings.openai_embedding_model,
    )
    return response.data[0].embedding


async def find_similar_feedback(embedding: list[float], limit: int = 5) -> list[dict[str, Any]]:
    """Return the most similar operator-accepted feedback cases."""
    pool = await get_pool()
    async with pool.acquire() as conn:
        rows = await conn.fetch(
            """
            SELECT
                f.id,
                f.decision,
                f.correct_root_cause,
                f.correct_action,
                f.operator_notes,
                c.discrepancy_type,
                c.root_cause,
                c.suggested_action,
                c.reasoning,
                1 - (f.embedding <=> $1::vector) AS similarity
            FROM ai_feedback f
            JOIN ai_classifications c ON c.id = f.classification_id
            WHERE f.decision = 'ACCEPTED'
              AND f.embedding IS NOT NULL
              AND 1 - (f.embedding <=> $1::vector) > $2
            ORDER BY f.embedding <=> $1::vector
            LIMIT $3
            """,
            str(embedding),
            settings.similarity_threshold,
            limit,
        )
        return [dict(r) for r in rows]


async def find_relevant_rules(embedding: list[float], limit: int = 3) -> list[dict[str, Any]]:
    """Retrieve business rules relevant to a discrepancy description."""
    pool = await get_pool()
    async with pool.acquire() as conn:
        rows = await conn.fetch(
            """
            SELECT title, content, category,
                   1 - (embedding <=> $1::vector) AS similarity
            FROM ai_business_rules
            WHERE embedding IS NOT NULL
              AND 1 - (embedding <=> $1::vector) > 0.60
            ORDER BY embedding <=> $1::vector
            LIMIT $2
            """,
            str(embedding),
            limit,
        )
        return [dict(r) for r in rows]


async def seed_business_rules() -> None:
    """Seed the business rules knowledge base on first run if empty."""
    pool = await get_pool()
    async with pool.acquire() as conn:
        count = await conn.fetchval("SELECT COUNT(*) FROM ai_business_rules")
        if count and count > 0:
            return

    rules = [
        {
            "title": "T+1 Settlement Timing",
            "category": "TIMING",
            "content": (
                "Bank statements typically reflect transactions with a T+1 or T+2 settlement delay. "
                "If an internal DEPOSIT or TRANSFER_CREDIT appears in the internal ledger today but "
                "is missing from the bank statement, it is likely a timing issue. "
                "Recommended action: WAIT_FOR_SETTLEMENT. Re-run reconciliation after 2 business days."
            ),
        },
        {
            "title": "Amount Tolerance for Rounding",
            "category": "ROUNDING",
            "content": (
                "Currency conversions and FX fees can introduce rounding differences of up to 0.02 in the same "
                "currency or up to 0.50 for cross-currency transactions. "
                "If AMOUNT_MISMATCH is less than 1.00 and the transaction description mentions 'FX' or 'conversion', "
                "this is likely a rounding error. Recommended action: CREATE_ADJUSTMENT."
            ),
        },
        {
            "title": "Duplicate Payment Detection",
            "category": "DUPLICATE",
            "content": (
                "A DUPLICATE discrepancy means two external statements matched the same internal transaction. "
                "This indicates the bank processed a payment twice. "
                "Verify the external reference IDs — if different, flag as FRAUD_SUSPECTED. "
                "If the same reference appears twice, it's a bank processing error. "
                "Recommended action: REQUEST_BANK_CONFIRMATION."
            ),
        },
        {
            "title": "Missing Internal Transaction",
            "category": "MISSING",
            "content": (
                "MISSING_INTERNAL means the bank has a record of a transaction but our internal ledger does not. "
                "Possible causes: system outage during transaction recording, message lost in transit, "
                "or a fraudulent external credit. "
                "Check event store for failed commands around the same timestamp. "
                "Recommended action: FLAG_FOR_INVESTIGATION if amount > 1000, otherwise MANUAL_REVIEW."
            ),
        },
        {
            "title": "Missing External Statement",
            "category": "MISSING",
            "content": (
                "MISSING_EXTERNAL means we have an internal transaction but the bank has no matching statement. "
                "Common for same-day withdrawals that have not cleared yet. "
                "If the transaction is older than 3 business days, escalate. "
                "Recommended action: WAIT_FOR_SETTLEMENT for recent transactions, ESCALATE for old ones."
            ),
        },
        {
            "title": "High-Value Transaction Escalation",
            "category": "ESCALATION",
            "content": (
                "Any discrepancy with an amount difference greater than 10,000 must be escalated regardless of type. "
                "These require senior operations review and must not be auto-resolved. "
                "Recommended action: ESCALATE."
            ),
        },
    ]

    pool = await get_pool()
    for rule in rules:
        try:
            vec = await embed(f"{rule['title']}: {rule['content']}")
            async with pool.acquire() as conn:
                await conn.execute(
                    """
                    INSERT INTO ai_business_rules (title, content, category, embedding)
                    VALUES ($1, $2, $3, $4::vector)
                    """,
                    rule["title"],
                    rule["content"],
                    rule["category"],
                    str(vec),
                )
        except Exception as e:
            log.warning("rule_seed_failed", title=rule["title"], error=str(e))

    log.info("business_rules_seeded", count=len(rules))
