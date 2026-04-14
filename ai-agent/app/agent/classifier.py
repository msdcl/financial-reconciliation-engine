"""
Rule-based fallback classifier used when the LLM is unavailable or rate-limited.
This ensures every discrepancy always gets a classification.
"""
from app.models.schemas import (
    ClassificationResult,
    DiscrepancyInput,
    DiscrepancyType,
    ResolutionAction,
    RootCause,
)


def rule_based_classify(discrepancy: DiscrepancyInput) -> ClassificationResult:
    """Deterministic classification using hard-coded business rules."""
    d_type = discrepancy.type
    amount = abs(discrepancy.amount_diff)

    # High-value escalation — applies to all types
    if amount > 10_000:
        return ClassificationResult(
            discrepancy_id=discrepancy.discrepancy_id,
            root_cause=RootCause.UNKNOWN,
            confidence=0.90,
            reasoning=f"Amount difference {amount:.2f} exceeds high-value threshold (10,000). Escalation required per policy.",
            suggested_action=ResolutionAction.ESCALATE,
            used_llm=False,
        )

    if d_type == DiscrepancyType.MISSING_EXTERNAL:
        if amount < 0.02:
            return ClassificationResult(
                discrepancy_id=discrepancy.discrepancy_id,
                root_cause=RootCause.ROUNDING_ERROR,
                confidence=0.85,
                reasoning="Internal transaction has no external counterpart and the amount is negligible — likely a rounding artefact.",
                suggested_action=ResolutionAction.AUTO_RESOLVE,
                used_llm=False,
            )
        return ClassificationResult(
            discrepancy_id=discrepancy.discrepancy_id,
            root_cause=RootCause.TIMING_DELAY,
            confidence=0.70,
            reasoning="Internal transaction recorded but no bank statement yet — typical T+1/T+2 settlement lag.",
            suggested_action=ResolutionAction.WAIT_FOR_SETTLEMENT,
            used_llm=False,
        )

    if d_type == DiscrepancyType.MISSING_INTERNAL:
        if amount > 1_000:
            return ClassificationResult(
                discrepancy_id=discrepancy.discrepancy_id,
                root_cause=RootCause.MISSING_COUNTERPART,
                confidence=0.75,
                reasoning="Bank statement has a large credit/debit with no internal record — potential system error or unrecorded transaction.",
                suggested_action=ResolutionAction.FLAG_FOR_INVESTIGATION,
                used_llm=False,
            )
        return ClassificationResult(
            discrepancy_id=discrepancy.discrepancy_id,
            root_cause=RootCause.BANK_PROCESSING_ERROR,
            confidence=0.65,
            reasoning="External statement with no internal match — may require bank confirmation.",
            suggested_action=ResolutionAction.REQUEST_BANK_CONFIRMATION,
            used_llm=False,
        )

    if d_type == DiscrepancyType.AMOUNT_MISMATCH:
        if amount < 1.0:
            return ClassificationResult(
                discrepancy_id=discrepancy.discrepancy_id,
                root_cause=RootCause.ROUNDING_ERROR,
                confidence=0.88,
                reasoning=f"Amount difference of {amount:.4f} is within rounding tolerance — likely FX or decimal rounding.",
                suggested_action=ResolutionAction.CREATE_ADJUSTMENT,
                used_llm=False,
            )
        return ClassificationResult(
            discrepancy_id=discrepancy.discrepancy_id,
            root_cause=RootCause.PARTIAL_PAYMENT,
            confidence=0.60,
            reasoning=f"Amount mismatch of {amount:.2f} — possible partial payment or fee deduction.",
            suggested_action=ResolutionAction.MANUAL_REVIEW,
            used_llm=False,
        )

    if d_type == DiscrepancyType.DUPLICATE:
        return ClassificationResult(
            discrepancy_id=discrepancy.discrepancy_id,
            root_cause=RootCause.DUPLICATE_SUBMISSION,
            confidence=0.92,
            reasoning="Two external statements matched the same internal transaction — duplicate bank processing.",
            suggested_action=ResolutionAction.REQUEST_BANK_CONFIRMATION,
            used_llm=False,
        )

    if d_type == DiscrepancyType.DATE_MISMATCH:
        return ClassificationResult(
            discrepancy_id=discrepancy.discrepancy_id,
            root_cause=RootCause.TIMING_DELAY,
            confidence=0.72,
            reasoning="Transaction amounts match but booking dates differ — typical settlement timing variation.",
            suggested_action=ResolutionAction.WAIT_FOR_SETTLEMENT,
            used_llm=False,
        )

    return ClassificationResult(
        discrepancy_id=discrepancy.discrepancy_id,
        root_cause=RootCause.UNKNOWN,
        confidence=0.30,
        reasoning="Could not classify automatically — requires manual review.",
        suggested_action=ResolutionAction.MANUAL_REVIEW,
        used_llm=False,
    )
