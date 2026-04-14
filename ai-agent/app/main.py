import asyncio
import contextlib
from collections.abc import AsyncGenerator

import structlog
from fastapi import FastAPI

from app.api.routes import router
from app.config import settings
from app.db.pgvector import init_db
from app.services.kafka_consumer import ReconEventConsumer

log = structlog.get_logger()

consumer: ReconEventConsumer | None = None
consumer_task: asyncio.Task | None = None


@contextlib.asynccontextmanager
async def lifespan(_app: FastAPI) -> AsyncGenerator[None]:
    global consumer, consumer_task

    await init_db()
    log.info("database_initialized")

    consumer = ReconEventConsumer()
    consumer_task = asyncio.create_task(consumer.start())
    log.info("kafka_consumer_started")

    yield

    if consumer:
        consumer.stop()
    if consumer_task:
        consumer_task.cancel()
        with contextlib.suppress(asyncio.CancelledError):
            await consumer_task
    log.info("shutdown_complete")


app = FastAPI(
    title="Reconciliation AI Agent",
    description="AI-powered anomaly detection and auto-classification for reconciliation discrepancies",
    version="0.1.0",
    lifespan=lifespan,
)

app.include_router(router, prefix="/api/ai")


@app.get("/health")
async def health():
    return {"status": "UP", "service": "ai-agent"}


if __name__ == "__main__":
    import uvicorn

    uvicorn.run("app.main:app", host=settings.host, port=settings.port, reload=True)
