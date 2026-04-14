"""
Orchestrates the full classification pipeline:
  1. Check rate limits
  2. Run LangGraph agent (or rule fallback)
  3. Persist the classification
  4. Track cost
"""
import time
from uuid import UUID

import structlog

from app.agent.graph import classify_discrepancy
from app.db.pgvector import get_pool
from app.models.schemas import ClassificationResult, DiscrepancyInput
from app.services.guardrails import RateLimiter, CostTracker

log = structlog.get_logger()

_rate_limiter: RateLimiter | None = None
_cost_tracker: CostTracker | None = None


def _get_rate_limiter() -> RateLimiter:
    global _rate_limiter
    if _rate_limiter is None:
        _rate_limiter = RateLimiter()
    return _rate_limiter


def _get_cost_tracker() -> CostTracker:
    global _cost_tracker
    if _cost_tracker is None:
        _cost_tracker = CostTracker()
    return _cost_tracker


async def classify_and_persist(discrepancy: DiscrepancyInput) -> ClassificationResult:
    """Full pipeline: rate-check → classify → persist → cost-track."""
    start = time.monotonic()
    rate_limiter = _get_rate_limiter()
    cost_tracker = _get_cost_tracker()

    # Rate limit check — fall back to rule-based if over limit
    use_llm = await rate_limiter.check_and_consume(discrepancy.account_id)
    budget_ok = await cost_tracker.within_budget()
    use_llm = use_llm and budget_ok

    result = await classify_discrepancy(discrepancy, use_llm=use_llm)

    elapsed_ms = int((time.monotonic() - start) * 1000)

    # Persist classification
    pool = await get_pool()
    async with pool.acquire() as conn:
        await conn.execute(
            """
            INSERT INTO ai_classifications
                (id, discrepancy_id, run_id, discrepancy_type, root_cause,
                 confidence, reasoning, suggested_action, similar_cases_used,
                 used_llm, cost_usd)
            VALUES ($1, $2, $3, $4, $5, $6, $7, $8, $9, $10, $11)
            ON CONFLICT (id) DO NOTHING
            """,
            result.discrepancy_id,   # use discrepancy_id as classification id for simplicity
            discrepancy.discrepancy_id,
            discrepancy.run_id,
            discrepancy.type.value,
            result.root_cause.value,
            result.confidence,
            result.reasoning,
            result.suggested_action.value,
            result.similar_cases_used,
            result.used_llm,
            result.cost_usd,
        )
        # Track cost separately
        if result.cost_usd > 0:
            await conn.execute(
                """
                INSERT INTO ai_cost_tracking
                    (classification_id, cost_usd, model)
                VALUES ($1, $2, $3)
                """,
                result.discrepancy_id,
                result.cost_usd,
                "gpt-4o-mini",
            )

    await cost_tracker.record_cost(result.cost_usd)

    log.info(
        "classification_complete",
        discrepancy_id=str(discrepancy.discrepancy_id),
        root_cause=result.root_cause.value,
        confidence=result.confidence,
        used_llm=result.used_llm,
        elapsed_ms=elapsed_ms,
        cost_usd=result.cost_usd,
    )
    return result


async def record_feedback(
    classification_id: UUID,
    decision: str,
    operator_notes: str | None,
    correct_root_cause: str | None,
    correct_action: str | None,
) -> UUID:
    """Store operator feedback and generate embedding for future RAG retrieval."""
    from app.services.embeddings import embed

    pool = await get_pool()

    # Build text for embedding from the classification context + feedback
    async with pool.acquire() as conn:
        row = await conn.fetchrow(
            "SELECT * FROM ai_classifications WHERE id = $1", classification_id
        )

    if row is None:
        raise ValueError(f"Classification {classification_id} not found")

    feedback_text = (
        f"Discrepancy type: {row['discrepancy_type']}. "
        f"Root cause classified as: {correct_root_cause or row['root_cause']}. "
        f"Action taken: {correct_action or row['suggested_action']}. "
        f"Reasoning: {row['reasoning']}. "
        f"Operator notes: {operator_notes or ''}. "
        f"Decision: {decision}."
    )

    try:
        embedding = await embed(feedback_text)
        embedding_str = str(embedding)
    except Exception:
        embedding_str = None

    async with pool.acquire() as conn:
        feedback_id = await conn.fetchval(
            """
            INSERT INTO ai_feedback
                (classification_id, decision, operator_notes,
                 correct_root_cause, correct_action, embedding)
            VALUES ($1, $2, $3, $4, $5, $6::vector)
            RETURNING id
            """,
            classification_id,
            decision,
            operator_notes,
            correct_root_cause,
            correct_action,
            embedding_str,
        )

    log.info("feedback_recorded",
             classification_id=str(classification_id),
             decision=decision,
             feedback_id=str(feedback_id))
    return feedback_id


async def get_stats() -> dict:
    pool = await get_pool()
    async with pool.acquire() as conn:
        total = await conn.fetchval("SELECT COUNT(*) FROM ai_classifications") or 0
        accepted = await conn.fetchval(
            "SELECT COUNT(*) FROM ai_feedback WHERE decision = 'ACCEPTED'") or 0
        rejected = await conn.fetchval(
            "SELECT COUNT(*) FROM ai_feedback WHERE decision = 'REJECTED'") or 0
        pending = total - accepted - rejected
        total_cost = await conn.fetchval(
            "SELECT COALESCE(SUM(cost_usd), 0) FROM ai_classifications") or 0.0
        avg_conf = await conn.fetchval(
            "SELECT AVG(confidence) FROM ai_classifications")
        today_count = await conn.fetchval(
            "SELECT COUNT(*) FROM ai_classifications WHERE created_at >= CURRENT_DATE") or 0
        today_cost = await conn.fetchval(
            "SELECT COALESCE(SUM(cost_usd), 0) FROM ai_classifications WHERE created_at >= CURRENT_DATE") or 0.0

    accuracy = round(accepted / (accepted + rejected), 4) if (accepted + rejected) > 0 else None

    return {
        "total_classifications": total,
        "accepted_count": accepted,
        "rejected_count": rejected,
        "pending_feedback_count": max(0, pending),
        "accuracy_rate": accuracy,
        "total_cost_usd": float(total_cost),
        "avg_confidence": float(avg_conf) if avg_conf else None,
        "classifications_today": today_count,
        "cost_today_usd": float(today_cost),
    }
