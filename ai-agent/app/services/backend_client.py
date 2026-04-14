"""
HTTP client for calling the Java backend REST API.
Authenticates once and caches the JWT token.
"""
from typing import Any

import httpx
import structlog

from app.config import settings

log = structlog.get_logger()

_token: str | None = None


async def _get_token() -> str:
    global _token
    if _token:
        return _token
    async with httpx.AsyncClient(base_url=settings.backend_base_url) as client:
        resp = await client.post(
            "/api/auth/login",
            json={"username": settings.backend_username, "password": settings.backend_password},
            timeout=10.0,
        )
        resp.raise_for_status()
        _token = resp.json()["token"]
        log.info("backend_authenticated")
        return _token


async def _get(path: str, **params: Any) -> Any:
    token = await _get_token()
    async with httpx.AsyncClient(base_url=settings.backend_base_url) as client:
        resp = await client.get(
            path,
            params=params,
            headers={"Authorization": f"Bearer {token}"},
            timeout=15.0,
        )
        if resp.status_code == 401:
            # Token expired — refresh once
            global _token
            _token = None
            token = await _get_token()
            resp = await client.get(
                path,
                params=params,
                headers={"Authorization": f"Bearer {token}"},
                timeout=15.0,
            )
        resp.raise_for_status()
        return resp.json()


async def get_account(account_id: str) -> dict:
    return await _get(f"/api/accounts/{account_id}")


async def get_transaction_history(account_id: str, limit: int = 20) -> list[dict]:
    result = await _get(f"/api/accounts/{account_id}/transactions", limit=limit)
    if isinstance(result, dict):
        return result.get("content", [])
    return result


async def get_account_state_at(account_id: str, iso_timestamp: str) -> dict:
    return await _get(f"/api/accounts/{account_id}/state", at=iso_timestamp)


async def get_run_discrepancies(run_id: str) -> list[dict]:
    return await _get(f"/api/reconciliation/runs/{run_id}/discrepancies")


async def get_reconciliation_run(run_id: str) -> dict:
    return await _get(f"/api/reconciliation/runs/{run_id}")
