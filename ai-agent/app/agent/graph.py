"""
LangGraph-based classification workflow.

Graph nodes:
  prepare_context → call_llm_with_tools → parse_result → [done]

The agent is given tools it can call (account info, transaction history, temporal query,
run context). After gathering context it produces a structured JSON classification.
"""
import json
import time
from typing import Annotated, TypedDict
from uuid import UUID

import structlog
from langchain_core.messages import AIMessage, BaseMessage, HumanMessage, SystemMessage
from langchain_openai import ChatOpenAI
from langgraph.graph import END, StateGraph
from langgraph.prebuilt import ToolNode

from app.agent.classifier import rule_based_classify
from app.agent.prompts import ANALYSIS_PROMPT, SYSTEM_PROMPT
from app.agent.tools import ALL_TOOLS
from app.config import settings
from app.models.schemas import (
    ClassificationResult,
    DiscrepancyInput,
    ResolutionAction,
    RootCause,
)
from app.services.embeddings import find_relevant_rules, find_similar_feedback, embed

log = structlog.get_logger()


def _merge_messages(left: list, right: list) -> list:
    return left + right


class AgentState(TypedDict):
    messages: Annotated[list[BaseMessage], _merge_messages]
    discrepancy: DiscrepancyInput
    result: ClassificationResult | None
    cost_usd: float
    prompt_tokens: int
    completion_tokens: int


def _build_llm() -> ChatOpenAI:
    return ChatOpenAI(
        model=settings.openai_model,
        api_key=settings.openai_api_key,
        temperature=0,
    ).bind_tools(ALL_TOOLS)


async def prepare_context_node(state: AgentState) -> dict:
    """Build the initial messages with business rules + similar cases."""
    disc = state["discrepancy"]

    # Build a text summary of the discrepancy for embedding lookup
    disc_text = (
        f"{disc.type.value} discrepancy on account {disc.account_id}. "
        f"Amount diff: {disc.amount_diff}. "
        f"Details: {disc.details_json or ''}"
    )

    embedding = await embed(disc_text)
    similar_cases = await find_similar_feedback(embedding, limit=settings.max_similar_cases)
    rules = await find_relevant_rules(embedding, limit=3)

    similar_text = "\n".join(
        f"- [{c['discrepancy_type']}] Root cause: {c['correct_root_cause'] or c['root_cause']}, "
        f"Action: {c['correct_action'] or c['suggested_action']} (similarity: {c['similarity']:.2f})"
        for c in similar_cases
    ) or "No similar resolved cases yet."

    rules_text = "\n".join(
        f"- {r['title']}: {r['content']}"
        for r in rules
    ) or "No specific business rules matched."

    system_msg = SystemMessage(content=SYSTEM_PROMPT.format(
        business_rules=rules_text,
        similar_cases=similar_text,
    ))
    human_msg = HumanMessage(content=ANALYSIS_PROMPT.format(
        discrepancy_id=str(disc.discrepancy_id),
        discrepancy_type=disc.type.value,
        account_id=disc.account_id,
        internal_txn_id=str(disc.internal_txn_id) if disc.internal_txn_id else "N/A",
        external_stmt_id=str(disc.external_stmt_id) if disc.external_stmt_id else "N/A",
        amount_diff=disc.amount_diff,
        details=disc.details_json or "{}",
        created_at=str(disc.created_at) if disc.created_at else "unknown",
        run_id=str(disc.run_id),
    ))

    return {
        "messages": [system_msg, human_msg],
        "cost_usd": 0.0,
        "prompt_tokens": 0,
        "completion_tokens": 0,
    }


async def call_llm_node(state: AgentState) -> dict:
    """Invoke the LLM. If it wants to call tools, the ToolNode handles that."""
    llm = _build_llm()
    response: AIMessage = await llm.ainvoke(state["messages"])

    # Accumulate token usage
    usage = response.usage_metadata or {}
    prompt_tokens = usage.get("input_tokens", 0)
    completion_tokens = usage.get("output_tokens", 0)
    # gpt-4o-mini pricing: ~$0.15/1M input, $0.60/1M output
    cost = (prompt_tokens * 0.15 + completion_tokens * 0.60) / 1_000_000

    return {
        "messages": [response],
        "prompt_tokens": state["prompt_tokens"] + prompt_tokens,
        "completion_tokens": state["completion_tokens"] + completion_tokens,
        "cost_usd": state["cost_usd"] + cost,
    }


def should_continue(state: AgentState) -> str:
    """Route: if the last message has tool calls, go to tools; otherwise parse."""
    last = state["messages"][-1]
    if isinstance(last, AIMessage) and last.tool_calls:
        return "tools"
    return "parse"


async def parse_result_node(state: AgentState) -> dict:
    """Extract the JSON classification from the final LLM message."""
    disc = state["discrepancy"]
    last = state["messages"][-1]
    content = last.content if isinstance(last, AIMessage) else ""

    try:
        # Find JSON block in response (may be wrapped in markdown)
        start = content.find("{")
        end = content.rfind("}") + 1
        if start == -1 or end == 0:
            raise ValueError("No JSON found in LLM response")
        data = json.loads(content[start:end])
        result = ClassificationResult(
            discrepancy_id=disc.discrepancy_id,
            root_cause=RootCause(data["root_cause"]),
            confidence=float(data["confidence"]),
            reasoning=data["reasoning"],
            suggested_action=ResolutionAction(data["suggested_action"]),
            similar_cases_used=len([m for m in state["messages"] if "similar" in str(m)]),
            used_llm=True,
            cost_usd=state["cost_usd"],
        )
    except Exception as e:
        log.warning("parse_failed", error=str(e), content=content[:200])
        result = rule_based_classify(disc)
        result = result.model_copy(update={"used_llm": False, "cost_usd": state["cost_usd"]})

    return {"result": result}


def build_graph() -> StateGraph:
    tool_node = ToolNode(ALL_TOOLS)

    graph = StateGraph(AgentState)
    graph.add_node("prepare_context", prepare_context_node)
    graph.add_node("call_llm", call_llm_node)
    graph.add_node("tools", tool_node)
    graph.add_node("parse_result", parse_result_node)

    graph.set_entry_point("prepare_context")
    graph.add_edge("prepare_context", "call_llm")
    graph.add_conditional_edges("call_llm", should_continue, {
        "tools": "tools",
        "parse": "parse_result",
    })
    graph.add_edge("tools", "call_llm")
    graph.add_edge("parse_result", END)

    return graph.compile()


_graph = None


def get_graph():
    global _graph
    if _graph is None:
        _graph = build_graph()
    return _graph


async def classify_discrepancy(
    discrepancy: DiscrepancyInput,
    use_llm: bool = True,
) -> ClassificationResult:
    """Entry point: classify a single discrepancy via the LangGraph agent or rule fallback."""
    if not use_llm or not settings.openai_api_key:
        log.info("using_rule_fallback", discrepancy_id=str(discrepancy.discrepancy_id))
        return rule_based_classify(discrepancy)

    try:
        graph = get_graph()
        initial_state: AgentState = {
            "messages": [],
            "discrepancy": discrepancy,
            "result": None,
            "cost_usd": 0.0,
            "prompt_tokens": 0,
            "completion_tokens": 0,
        }
        final_state = await graph.ainvoke(initial_state)
        return final_state["result"]
    except Exception as e:
        log.error("llm_classification_failed", error=str(e),
                  discrepancy_id=str(discrepancy.discrepancy_id))
        if settings.fallback_on_llm_failure:
            return rule_based_classify(discrepancy)
        raise
