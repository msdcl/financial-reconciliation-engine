"""
Guardrails: Redis-based rate limiting + monthly cost budget enforcement.
"""
import structlog
import redis.asyncio as aioredis

from app.config import settings

log = structlog.get_logger()

_redis: aioredis.Redis | None = None


def _get_redis() -> aioredis.Redis:
    global _redis
    if _redis is None:
        _redis = aioredis.Redis(
            host=settings.redis_host,
            port=settings.redis_port,
            decode_responses=True,
        )
    return _redis


class RateLimiter:
    """
    Sliding-window rate limiter backed by Redis.

    Two limits:
      - Global: max N LLM calls per minute across all accounts
      - Per-account: max M LLM calls per minute for a single account

    Returns False (use rule fallback) when either limit is exceeded.
    """

    GLOBAL_KEY = "ai_agent:rate:global"
    ACCOUNT_KEY_PREFIX = "ai_agent:rate:acct:"
    WINDOW_SECONDS = 60

    async def check_and_consume(self, account_id: str) -> bool:
        r = _get_redis()
        try:
            pipe = r.pipeline()
            global_key = self.GLOBAL_KEY
            acct_key = f"{self.ACCOUNT_KEY_PREFIX}{account_id}"

            pipe.incr(global_key)
            pipe.expire(global_key, self.WINDOW_SECONDS)
            pipe.incr(acct_key)
            pipe.expire(acct_key, self.WINDOW_SECONDS)

            results = await pipe.execute()
            global_count = results[0]
            acct_count = results[2]

            if global_count > settings.rate_limit_per_minute:
                log.warning("rate_limit_global", count=global_count)
                return False
            if acct_count > settings.rate_limit_per_account_per_minute:
                log.warning("rate_limit_account", account_id=account_id, count=acct_count)
                return False
            return True
        except Exception as e:
            log.warning("rate_limit_redis_error", error=str(e))
            # Redis unavailable → allow LLM (fail open)
            return True


class CostTracker:
    """
    Tracks cumulative LLM cost in Redis. Returns False when monthly budget is exceeded.
    """

    MONTHLY_KEY = "ai_agent:cost:monthly"

    async def within_budget(self) -> bool:
        r = _get_redis()
        try:
            val = await r.get(self.MONTHLY_KEY)
            spent = float(val) if val else 0.0
            if spent >= settings.max_monthly_cost_usd:
                log.warning("cost_budget_exceeded", spent_usd=spent,
                            limit_usd=settings.max_monthly_cost_usd)
                return False
            return True
        except Exception as e:
            log.warning("cost_tracker_redis_error", error=str(e))
            return True  # fail open

    async def record_cost(self, cost_usd: float) -> None:
        if cost_usd <= 0:
            return
        r = _get_redis()
        try:
            pipe = r.pipeline()
            pipe.incrbyfloat(self.MONTHLY_KEY, cost_usd)
            # Expire at end of month (30 days is close enough for a portfolio project)
            pipe.expire(self.MONTHLY_KEY, 30 * 24 * 3600)
            await pipe.execute()
        except Exception as e:
            log.warning("cost_record_failed", error=str(e))

    async def get_total_spent(self) -> float:
        r = _get_redis()
        try:
            val = await r.get(self.MONTHLY_KEY)
            return float(val) if val else 0.0
        except Exception:
            return 0.0
