"""
Kafka consumer: subscribes to 'reconciliation-events' and triggers
the AI agent to classify any DISCREPANCY_CREATED events automatically.
"""
import asyncio
import json
from datetime import datetime
from uuid import UUID

import structlog
from confluent_kafka import Consumer, KafkaError, KafkaException

from app.config import settings
from app.models.schemas import DiscrepancyInput, DiscrepancyType

log = structlog.get_logger()


class ReconEventConsumer:
    """
    Polls the reconciliation-events Kafka topic and dispatches discrepancy
    classification jobs. Runs in a background asyncio task.
    """

    TOPIC = "reconciliation-events"

    def __init__(self) -> None:
        self._running = False
        self._consumer: Consumer | None = None

    def _build_consumer(self) -> Consumer:
        return Consumer({
            "bootstrap.servers": settings.kafka_bootstrap_servers,
            "group.id": settings.kafka_group_id,
            "auto.offset.reset": "earliest",
            "enable.auto.commit": False,
            "session.timeout.ms": 30_000,
            "max.poll.interval.ms": 300_000,
        })

    async def start(self) -> None:
        self._running = True
        # Lazy import to avoid circular deps at module load
        from app.services.classification_service import classify_and_persist

        loop = asyncio.get_event_loop()
        self._consumer = self._build_consumer()
        self._consumer.subscribe([self.TOPIC])
        log.info("kafka_consumer_subscribed", topic=self.TOPIC)

        try:
            while self._running:
                # poll is blocking; run in executor so we don't block the event loop
                msg = await loop.run_in_executor(None, self._consumer.poll, 1.0)

                if msg is None:
                    continue
                if msg.error():
                    if msg.error().code() == KafkaError._PARTITION_EOF:
                        continue
                    log.error("kafka_error", error=str(msg.error()))
                    continue

                try:
                    event = json.loads(msg.value().decode("utf-8"))
                    event_type = event.get("eventType") or event.get("type")

                    if event_type == "DISCREPANCY_CREATED":
                        await self._handle_discrepancy_event(event, classify_and_persist)

                    self._consumer.commit(msg)
                except Exception as e:
                    log.error("event_processing_failed", error=str(e), offset=msg.offset())
        except KafkaException as e:
            log.error("kafka_fatal", error=str(e))
        finally:
            if self._consumer:
                self._consumer.close()
            log.info("kafka_consumer_stopped")

    def stop(self) -> None:
        self._running = False

    async def _handle_discrepancy_event(self, event: dict, classify_fn) -> None:
        """Parse a DISCREPANCY_CREATED event and schedule classification."""
        try:
            payload = event.get("payload") or event
            disc = DiscrepancyInput(
                discrepancy_id=UUID(payload["discrepancyId"]),
                run_id=UUID(payload["runId"]),
                type=DiscrepancyType(payload["type"]),
                account_id=payload["accountId"],
                internal_txn_id=UUID(payload["internalTxnId"]) if payload.get("internalTxnId") else None,
                external_stmt_id=UUID(payload["externalStmtId"]) if payload.get("externalStmtId") else None,
                amount_diff=float(payload.get("amountDiff", 0)),
                details_json=payload.get("details"),
                created_at=datetime.fromisoformat(payload["createdAt"]) if payload.get("createdAt") else None,
            )
            # Fire and forget — don't block the consumer loop
            asyncio.create_task(classify_fn(disc))
            log.info("discrepancy_queued", discrepancy_id=str(disc.discrepancy_id))
        except Exception as e:
            log.error("discrepancy_parse_failed", error=str(e), event=str(event)[:200])
