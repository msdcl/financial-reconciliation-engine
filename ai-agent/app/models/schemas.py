from datetime import datetime
from enum import Enum
from typing import Optional
from uuid import UUID

from pydantic import BaseModel, Field


class DiscrepancyType(str, Enum):
    MISSING_EXTERNAL = "MISSING_EXTERNAL"
    MISSING_INTERNAL = "MISSING_INTERNAL"
    AMOUNT_MISMATCH = "AMOUNT_MISMATCH"
    DATE_MISMATCH = "DATE_MISMATCH"
    DUPLICATE = "DUPLICATE"


class RootCause(str, Enum):
    TIMING_DELAY = "TIMING_DELAY"
    ROUNDING_ERROR = "ROUNDING_ERROR"
    DUPLICATE_SUBMISSION = "DUPLICATE_SUBMISSION"
    MISSING_COUNTERPART = "MISSING_COUNTERPART"
    CURRENCY_CONVERSION = "CURRENCY_CONVERSION"
    PARTIAL_PAYMENT = "PARTIAL_PAYMENT"
    BANK_PROCESSING_ERROR = "BANK_PROCESSING_ERROR"
    SYSTEM_ERROR = "SYSTEM_ERROR"
    FRAUD_SUSPECTED = "FRAUD_SUSPECTED"
    MANUAL_ENTRY_ERROR = "MANUAL_ENTRY_ERROR"
    UNKNOWN = "UNKNOWN"


class ResolutionAction(str, Enum):
    AUTO_RESOLVE = "AUTO_RESOLVE"
    WAIT_FOR_SETTLEMENT = "WAIT_FOR_SETTLEMENT"
    REQUEST_BANK_CONFIRMATION = "REQUEST_BANK_CONFIRMATION"
    MANUAL_REVIEW = "MANUAL_REVIEW"
    FLAG_FOR_INVESTIGATION = "FLAG_FOR_INVESTIGATION"
    CREATE_ADJUSTMENT = "CREATE_ADJUSTMENT"
    ESCALATE = "ESCALATE"


class FeedbackDecision(str, Enum):
    ACCEPTED = "ACCEPTED"
    REJECTED = "REJECTED"


# --- Request / Response models ---


class DiscrepancyInput(BaseModel):
    discrepancy_id: UUID
    run_id: UUID
    type: DiscrepancyType
    account_id: str
    internal_txn_id: Optional[UUID] = None
    external_stmt_id: Optional[UUID] = None
    amount_diff: float
    details_json: Optional[str] = None
    created_at: Optional[datetime] = None


class ClassificationResult(BaseModel):
    discrepancy_id: UUID
    root_cause: RootCause
    confidence: float = Field(ge=0.0, le=1.0)
    reasoning: str
    suggested_action: ResolutionAction
    similar_cases_used: int = 0
    used_llm: bool = True
    cost_usd: float = 0.0


class AnalyzeRequest(BaseModel):
    discrepancies: list[DiscrepancyInput]


class AnalyzeResponse(BaseModel):
    classifications: list[ClassificationResult]
    total_cost_usd: float
    processing_time_ms: int


class FeedbackRequest(BaseModel):
    classification_id: UUID
    decision: FeedbackDecision
    operator_notes: Optional[str] = None
    correct_root_cause: Optional[RootCause] = None
    correct_action: Optional[ResolutionAction] = None


class FeedbackResponse(BaseModel):
    feedback_id: UUID
    message: str


class AgentStats(BaseModel):
    total_classifications: int
    accepted_count: int
    rejected_count: int
    pending_feedback_count: int
    accuracy_rate: Optional[float] = None
    total_cost_usd: float
    avg_confidence: Optional[float] = None
    classifications_today: int
    cost_today_usd: float
