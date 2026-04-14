import time
from uuid import UUID

import structlog
from fastapi import APIRouter, HTTPException

from app.models.schemas import (
    AgentStats,
    AnalyzeRequest,
    AnalyzeResponse,
    ClassificationResult,
    FeedbackRequest,
    FeedbackResponse,
)
from app.services.classification_service import (
    classify_and_persist,
    get_stats,
    record_feedback,
)
from app.services.embeddings import seed_business_rules

log = structlog.get_logger()
router = APIRouter()


@router.post("/analyze", response_model=AnalyzeResponse)
async def analyze(request: AnalyzeRequest) -> AnalyzeResponse:
    """
    Classify one or more reconciliation discrepancies via the AI agent.
    Each discrepancy is run through the LangGraph workflow (or rule fallback).
    """
    start = time.monotonic()
    classifications: list[ClassificationResult] = []
    total_cost = 0.0

    for disc in request.discrepancies:
        try:
            result = await classify_and_persist(disc)
            classifications.append(result)
            total_cost += result.cost_usd
        except Exception as e:
            log.error("analyze_error", discrepancy_id=str(disc.discrepancy_id), error=str(e))
            raise HTTPException(status_code=500, detail=f"Classification failed: {e}")

    elapsed_ms = int((time.monotonic() - start) * 1000)
    return AnalyzeResponse(
        classifications=classifications,
        total_cost_usd=total_cost,
        processing_time_ms=elapsed_ms,
    )


@router.get("/classifications/{discrepancy_id}", response_model=ClassificationResult)
async def get_classification(discrepancy_id: UUID) -> ClassificationResult:
    """Retrieve the most recent classification for a discrepancy."""
    from app.db.pgvector import get_pool
    pool = await get_pool()
    async with pool.acquire() as conn:
        row = await conn.fetchrow(
            """
            SELECT * FROM ai_classifications
            WHERE discrepancy_id = $1
            ORDER BY created_at DESC
            LIMIT 1
            """,
            discrepancy_id,
        )
    if row is None:
        raise HTTPException(status_code=404, detail="Classification not found")

    from app.models.schemas import RootCause, ResolutionAction
    return ClassificationResult(
        discrepancy_id=UUID(str(row["discrepancy_id"])),
        root_cause=RootCause(row["root_cause"]),
        confidence=row["confidence"],
        reasoning=row["reasoning"],
        suggested_action=ResolutionAction(row["suggested_action"]),
        similar_cases_used=row["similar_cases_used"],
        used_llm=row["used_llm"],
        cost_usd=row["cost_usd"],
    )


@router.get("/classifications", response_model=list[ClassificationResult])
async def list_classifications(limit: int = 50, offset: int = 0):
    """List recent classifications, newest first."""
    from app.db.pgvector import get_pool
    from app.models.schemas import RootCause, ResolutionAction
    pool = await get_pool()
    async with pool.acquire() as conn:
        rows = await conn.fetch(
            """
            SELECT * FROM ai_classifications
            ORDER BY created_at DESC
            LIMIT $1 OFFSET $2
            """,
            limit,
            offset,
        )
    return [
        ClassificationResult(
            discrepancy_id=UUID(str(r["discrepancy_id"])),
            root_cause=RootCause(r["root_cause"]),
            confidence=r["confidence"],
            reasoning=r["reasoning"],
            suggested_action=ResolutionAction(r["suggested_action"]),
            similar_cases_used=r["similar_cases_used"],
            used_llm=r["used_llm"],
            cost_usd=r["cost_usd"],
        )
        for r in rows
    ]


@router.post("/feedback", response_model=FeedbackResponse)
async def submit_feedback(request: FeedbackRequest) -> FeedbackResponse:
    """
    Record operator feedback for a classification (accepted/rejected).
    Feedback is embedded and stored in pgvector for future RAG retrieval.
    """
    try:
        feedback_id = await record_feedback(
            classification_id=request.classification_id,
            decision=request.decision.value,
            operator_notes=request.operator_notes,
            correct_root_cause=request.correct_root_cause.value if request.correct_root_cause else None,
            correct_action=request.correct_action.value if request.correct_action else None,
        )
        return FeedbackResponse(
            feedback_id=feedback_id,
            message="Feedback recorded. Thank you — this improves future classifications.",
        )
    except ValueError as e:
        raise HTTPException(status_code=404, detail=str(e))
    except Exception as e:
        log.error("feedback_error", error=str(e))
        raise HTTPException(status_code=500, detail=str(e))


@router.get("/stats", response_model=AgentStats)
async def stats() -> AgentStats:
    """Overall agent statistics: accuracy, cost, throughput."""
    data = await get_stats()
    return AgentStats(**data)


@router.post("/admin/seed-rules", status_code=202)
async def seed_rules():
    """Seed the business rules knowledge base (idempotent — skips if already seeded)."""
    await seed_business_rules()
    return {"message": "Business rules seeded"}
