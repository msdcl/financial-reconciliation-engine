"""
LangChain tools the agent can invoke to gather context before classifying a discrepancy.
"""
import json
from typing import Any

import structlog
from langchain_core.tools import tool

from app.services import backend_client

log = structlog.get_logger()


@tool
async def get_account_info(account_id: str) -> str:
    """
    Retrieve current balance, currency and version for an account.
    Use this to understand the current state of the account involved in the discrepancy.
    Input: account_id (string)
    """
    try:
        data = await backend_client.get_account(account_id)
        return json.dumps(data, default=str)
    except Exception as e:
        return json.dumps({"error": str(e)})


@tool
async def get_recent_transactions(account_id: str) -> str:
    """
    Retrieve the 20 most recent transactions for an account.
    Use this to look for patterns: repeated amounts, frequent small transactions, timing gaps.
    Input: account_id (string)
    """
    try:
        data = await backend_client.get_transaction_history(account_id, limit=20)
        return json.dumps(data, default=str)
    except Exception as e:
        return json.dumps({"error": str(e)})


@tool
async def get_account_state_at_time(account_id: str, iso_timestamp: str) -> str:
    """
    Get the account balance as it was at a specific point in time (temporal query).
    Use this to verify what the balance was when a disputed transaction occurred.
    Input: account_id (string), iso_timestamp (ISO 8601 string, e.g. '2024-01-15T10:30:00Z')
    """
    try:
        data = await backend_client.get_account_state_at(account_id, iso_timestamp)
        return json.dumps(data, default=str)
    except Exception as e:
        return json.dumps({"error": str(e)})


@tool
async def get_run_context(run_id: str) -> str:
    """
    Retrieve the full reconciliation run summary: total internal/external counts,
    matched count, discrepancy count, and period dates.
    Use this to understand the scale and context of the run this discrepancy belongs to.
    Input: run_id (string UUID)
    """
    try:
        run = await backend_client.get_reconciliation_run(run_id)
        discrepancies = await backend_client.get_run_discrepancies(run_id)
        # Summarise discrepancy type distribution
        type_counts: dict[str, int] = {}
        for d in discrepancies:
            t = d.get("type", "UNKNOWN")
            type_counts[t] = type_counts.get(t, 0) + 1
        return json.dumps({
            "run": run,
            "discrepancy_type_distribution": type_counts,
        }, default=str)
    except Exception as e:
        return json.dumps({"error": str(e)})


ALL_TOOLS: list[Any] = [
    get_account_info,
    get_recent_transactions,
    get_account_state_at_time,
    get_run_context,
]
