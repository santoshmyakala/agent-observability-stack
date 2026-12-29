"""
OpenLLMetry demo: the same banking agent idea in Python.

OpenLLMetry (traceloop-sdk) auto-instruments the OpenAI client, so every
LLM call becomes a GenAI span without manual code. The @workflow / @task
decorators add the agent and tool spans around them. Spans go to the
OpenTelemetry Collector (TRACELOOP_BASE_URL), which fans them out to
Jaeger, Langfuse, Opik, MLflow and Laminar.
"""

import json
import os
import sys
import time

from openai import OpenAI
from traceloop.sdk import Traceloop
from traceloop.sdk.decorators import task, workflow

Traceloop.init(
    app_name="banking-agent-python",
    disable_batch=True,  # send spans immediately; fine for a demo
)

client = OpenAI(
    base_url=os.getenv("LLM_BASE_URL", "http://localhost:11434/v1"),
    api_key=os.getenv("LLM_API_KEY") or "ollama",  # Ollama ignores the key
)
MODEL = os.getenv("LLM_MODEL", "llama3.2")
MAX_STEPS = int(os.getenv("AGENT_MAX_STEPS", "5"))

RATES_TO_SEK = {"SEK": 1.0, "EUR": 11.50, "USD": 10.60, "INR": 0.125}
BALANCES = {"ACC-1001": ("SEK", 24850.75), "ACC-2002": ("EUR", 1310.20)}

TOOLS = [
    {
        "type": "function",
        "function": {
            "name": "get_account_balance",
            "description": "Get the current balance of a bank account.",
            "parameters": {
                "type": "object",
                "properties": {"account_id": {"type": "string", "description": "e.g. ACC-1001"}},
                "required": ["account_id"],
            },
        },
    },
    {
        "type": "function",
        "function": {
            "name": "convert_currency",
            "description": "Convert an amount between SEK, EUR, USD and INR.",
            "parameters": {
                "type": "object",
                "properties": {
                    "amount": {"type": "number"},
                    "from": {"type": "string"},
                    "to": {"type": "string"},
                },
                "required": ["amount", "from", "to"],
            },
        },
    },
]


@task(name="get_account_balance")
def get_account_balance(account_id: str) -> dict:
    if account_id not in BALANCES:
        return {"error": f"Account not found: {account_id}"}
    currency, balance = BALANCES[account_id]
    return {"account_id": account_id, "currency": currency, "balance": balance}


@task(name="convert_currency")
def convert_currency(amount: float, **kw) -> dict:
    src, dst = str(kw.get("from", "")).upper(), str(kw.get("to", "")).upper()
    if src not in RATES_TO_SEK or dst not in RATES_TO_SEK:
        return {"error": f"Unsupported currency. Supported: {list(RATES_TO_SEK)}"}
    result = round(float(amount) * RATES_TO_SEK[src] / RATES_TO_SEK[dst], 2)
    return {"amount": amount, "from": src, "to": dst, "result": result, "note": "Demo rates"}


TOOL_FUNCS = {"get_account_balance": get_account_balance, "convert_currency": convert_currency}


@workflow(name="banking-agent")
def run_agent(question: str) -> str:
    messages = [
        {
            "role": "system",
            "content": "You are a banking assistant. The user owns ACC-1001 (SEK) and ACC-2002 (EUR). "
            "Use tools for numbers and never invent them. Keep answers short.",
        },
        {"role": "user", "content": question},
    ]
    for _ in range(MAX_STEPS):
        resp = client.chat.completions.create(model=MODEL, messages=messages, tools=TOOLS, temperature=0.2)
        msg = resp.choices[0].message
        if not msg.tool_calls:
            return msg.content or ""
        messages.append(msg.model_dump(exclude_none=True))
        for call in msg.tool_calls:
            fn = TOOL_FUNCS.get(call.function.name)
            try:
                args = json.loads(call.function.arguments or "{}")
            except json.JSONDecodeError:
                args = {}
            result = fn(**args) if fn else {"error": f"Unknown tool: {call.function.name}"}
            messages.append({"role": "tool", "tool_call_id": call.id, "content": json.dumps(result)})
    return f"Sorry, I could not finish within {MAX_STEPS} steps."


if __name__ == "__main__":
    questions = sys.argv[1:] or [
        "What is the balance on ACC-1001?",
        "How much is my EUR account worth in SEK?",
        "What is the balance on ACC-9999?",  # produces a tool error span on purpose
    ]
    for q in questions:
        print(f"\n> {q}")
        print(run_agent(q))
    time.sleep(2)  # give the exporter a moment before the container exits
