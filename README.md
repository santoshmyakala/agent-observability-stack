# agent-observability-stack

[![ci](https://github.com/santoshmyakala/agent-observability-stack/actions/workflows/ci.yml/badge.svg)](https://github.com/santoshmyakala/agent-observability-stack/actions/workflows/ci.yml)
![Java](https://img.shields.io/badge/Java-21-blue)
![Spring Boot](https://img.shields.io/badge/Spring%20Boot-3.4-6db33f)
![OpenTelemetry](https://img.shields.io/badge/OpenTelemetry-GenAI%20semconv-425cc7)
![Backends](https://img.shields.io/badge/backends-5-orange)
![Licence](https://img.shields.io/badge/licence-MIT-lightgrey)

One AI agent, instrumented once with OpenTelemetry, traced in five open-source observability
tools at the same time: **Langfuse**, **Opik**, **OpenLLMetry**, **MLflow Tracing** and **Laminar**.

The agent is a tool-calling banking assistant written in Spring Boot. It answers questions such
as *"How much is my EUR account worth in SEK?"* by calling an LLM, running tools and calling the
LLM again. Every step becomes a span. An OpenTelemetry Collector receives the spans once and
delivers them to every backend, so the same request can be compared side by side across tools.

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/architecture-dark.svg">
  <img alt="Architecture: agents send OTLP to the OpenTelemetry Collector, which fans out to Jaeger, Langfuse, Opik, MLflow and Laminar" src="docs/architecture-light.svg">
</picture>

## What each part does

| Component | Role | Tech | Port |
|---|---|---|---|
| `banking-agent` | Tool-calling agent, manual GenAI spans | Java 21, Spring Boot 3.4, OpenTelemetry API | 8080 |
| `banking-agent-python` | Same agent, auto-instrumented | Python 3.12, OpenLLMetry (`traceloop-sdk`) | – |
| `ollama` | Local LLM behind an OpenAI-compatible API | Ollama, `llama3.2` | 11434 |
| `otel-collector` | Receives OTLP once, batches, fans out to all backends | OpenTelemetry Collector Contrib | 4317, 4318 |
| `jaeger` | Generic tracing UI, no LLM knowledge | Jaeger all-in-one | 16686 |
| Langfuse | Traces, sessions, users, prompt management, evals | Self-hosted, official compose | 3000 |
| Opik | Traces, LLM-as-a-judge metrics, datasets, experiments | Self-hosted, `opik.sh` | 5173 |
| MLflow Tracing | Traces next to experiments and models | MLflow 3.7+, SQLite store | 5000 |
| Laminar | Agent-focused traces, sessions, browser recordings | Self-hosted, official compose | 5667 |

## Trace anatomy

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/trace-anatomy-dark.svg">
  <img alt="One request produces an invoke_agent span with chat and execute_tool children" src="docs/trace-anatomy-light.svg">
</picture>

Every user request produces one trace with this shape:

```
invoke_agent banking-agent                 root span, one per request
├── chat llama3.2                          LLM asks for a tool (finish_reason=tool_calls)
├── execute_tool get_account_balance       mock banking tool
└── chat llama3.2                          LLM writes the final answer (finish_reason=stop)
```

Spans follow the OpenTelemetry GenAI semantic conventions, so each backend can read them
without a vendor SDK:

| Span | Key attributes |
|---|---|
| `invoke_agent` | `gen_ai.operation.name`, `gen_ai.agent.name`, `gen_ai.conversation.id`, `session.id`, `user.id`, total `gen_ai.usage.*` |
| `chat {model}` | `gen_ai.provider.name`, `gen_ai.request.model`, `gen_ai.response.model`, `gen_ai.usage.input_tokens`, `gen_ai.usage.output_tokens`, `gen_ai.response.finish_reasons`, `gen_ai.input.messages`, `gen_ai.output.messages` |
| `execute_tool {name}` | `gen_ai.tool.name`, `gen_ai.tool.call.id`, `gen_ai.tool.call.arguments`, `gen_ai.tool.call.result` |
| all | `langfuse.observation.type` / `input` / `output` for richer Langfuse panels; ignored elsewhere |

Errors are recorded on the span (`recordException`, status `ERROR`, `error.type`). A tool that
returns an error object marks its span as failed, which makes bad runs easy to filter.

## How each backend receives traces

| Backend | Protocol from collector | Endpoint | Auth |
|---|---|---|---|
| Jaeger | OTLP/gRPC | `jaeger:4317` | none |
| Langfuse | OTLP/HTTP | `/api/public/otel/v1/traces` | `Authorization: Bearer <secret key>`, `langfuse-project-id` |
| Opik | OTLP/HTTP | `/api/v1/private/otel/v1/traces` | `projectName`, `Comet-Workspace` |
| MLflow | OTLP/HTTP | `/v1/traces` | `x-mlflow-experiment-id` |
| Laminar | OTLP/gRPC | `:8001` | lowercase `authorization: Bearer <project key>` |

Each exporter has its own queue and retry limit. A backend that is not running only logs retries
and drops its copy; the others keep working. You can run one tool or all five.

## Using it

### Prerequisites

- Docker with Compose v2
- About 8 GB of free RAM for the core stack, more for each extra backend (Langfuse and Opik are the heaviest)
- `git`, `curl`, `openssl`

### 1. Start the core stack

```bash
cp .env.example .env
docker compose up -d --build
```

This starts Ollama (and pulls `llama3.2` on first run), the collector, Jaeger and the Java agent.

```bash
curl -s localhost:8080/actuator/health      # {"status":"UP"}
./scripts/demo-traffic.sh                   # five questions, one session
```

Open Jaeger at `http://localhost:16686` and pick the service `banking-agent`.

### 2. Add the observability backends

Start any of them, in any order:

```bash
./scripts/start-backend.sh langfuse
./scripts/start-backend.sh opik
./scripts/start-backend.sh mlflow
./scripts/start-backend.sh laminar
```

Put the keys they give you into `.env`, then reload the collector and send traffic again:

```bash
docker compose restart otel-collector
./scripts/demo-traffic.sh
```

### 3. Run the OpenLLMetry agent

```bash
docker compose --profile python run --rm python-agent
docker compose --profile python run --rm python-agent "Convert 1000 SEK to EUR"
```

Its traces appear as service `banking-agent-python` in every backend that is running.

### Using OpenAI instead of Ollama

```bash
# .env
LLM_BASE_URL=https://api.openai.com/v1
LLM_API_KEY=sk-...
LLM_MODEL=gpt-4o-mini
LLM_PROVIDER=openai
```

Any OpenAI-compatible server works the same way (Azure OpenAI, vLLM, LM Studio).

## Working with each tool

### Jaeger (baseline)

The control group. It knows nothing about LLMs, yet it shows the full span tree, timings and every
`gen_ai.*` attribute, because the data is plain OpenTelemetry.

- Find slow requests: sort traces by duration and check which `chat` span dominates.
- Compare two traces to see an extra tool call or a retry.
- Search by tag, for example `gen_ai.tool.name=convert_currency` or `error=true`.

### Langfuse

Setup: [`tools/langfuse`](tools/langfuse/README.md).

- **Traces**: agent, generation and tool observations with input and output panels.
- **Sessions**: all requests with the same `sessionId` as one conversation.
- **Users**: usage per `user.id`.
- **Generations**: tokens and latency per model; add model prices to get cost per trace.
- **Prompt management**: move the system prompt into Langfuse and version it.
- **Evaluations**: score traces manually or with LLM-as-a-judge.

### Opik

Setup: [`tools/opik`](tools/opik/README.md).

- **Traces**: span tree with timings and token counts in the `banking-agent` project.
- **Feedback scores**: annotate answers as correct or incorrect.
- **Datasets and experiments**: save traces as test cases, rerun them after a prompt or model change and compare scores.
- **Hallucination check**: the `ACC-9999` question must answer "account not found". Any number in that answer is a hallucination.

### OpenLLMetry

Setup and Java vs Python comparison: [`tools/openllmetry`](tools/openllmetry/README.md).

- Auto-instruments the OpenAI client in Python with no manual span code.
- `@workflow` and `@task` decorators create the agent and tool spans.
- Shows the main idea of the project: LLM traces are just OpenTelemetry, so they fit into the tools a team already runs.

### MLflow Tracing

Setup: [`tools/mlflow`](tools/mlflow/README.md).

- **Traces tab** of the Default experiment (or the one set in `MLFLOW_EXPERIMENT_ID`).
- Inputs, outputs and attributes per span; tag and assess traces.
- Useful when a team already tracks models and experiments in MLflow.

### Laminar

Setup: [`tools/laminar`](tools/laminar/README.md).

- Agent traces and sessions, received over OTLP/gRPC.
- Labeling and evaluations on runs.
- Next step: a browser agent whose screen recording shows next to its trace.

### Side-by-side summary

| | Jaeger | Langfuse | Opik | MLflow | Laminar |
|---|---|---|---|---|---|
| Span tree and timings | yes | yes | yes | yes | yes |
| LLM input/output panels | raw attributes | yes | yes | yes | yes |
| Token usage per call | raw attributes | yes | yes | yes | yes |
| Sessions / conversations | tag search | yes | threads | tags | yes |
| Prompt management | no | yes | yes | yes | no |
| Built-in evaluations | no | yes | yes | yes | yes |
| Browser agent recordings | no | no | no | no | yes |
| Operational weight | light | heavy | heavy | light | medium |

## HTTP API

| Method | Route | Purpose |
|---|---|---|
| `POST` | `/api/chat` | Ask the agent a question |
| `GET` | `/actuator/health` | Liveness |

```bash
curl -s -X POST localhost:8080/api/chat \
  -H 'Content-Type: application/json' \
  -d '{"sessionId":"s-1","userId":"demo-user","message":"How much is my EUR account worth in SEK?"}'
```

```json
{
  "answer": "Your EUR account holds 1,310.20 EUR, which is about 15,067.30 SEK at demo rates.",
  "toolsUsed": ["get_account_balance", "convert_currency"],
  "steps": 3,
  "inputTokens": 1042,
  "outputTokens": 96,
  "traceId": "4bf92f3577b34da6a3ce929d0e0e4736"
}
```

`traceId` is the same id in every backend, so one request can be opened in all five UIs.
`sessionId` and `userId` are optional.

### Agent tools

| Tool | Arguments | Returns |
|---|---|---|
| `get_account_balance` | `account_id` | currency and balance |
| `get_recent_transactions` | `account_id` | latest transactions |
| `convert_currency` | `amount`, `from`, `to` | converted amount (SEK, EUR, USD, INR) |

All data is mock and in memory. Demo accounts: `ACC-1001` (SEK) and `ACC-2002` (EUR).

## Configuration

| Variable | Default | Used by |
|---|---|---|
| `LLM_BASE_URL` | `http://ollama:11434/v1` | agents |
| `LLM_API_KEY` | empty | agents |
| `LLM_MODEL` | `llama3.2` | agents, model pull |
| `LLM_PROVIDER` | `ollama` | `gen_ai.provider.name` |
| `AGENT_MAX_STEPS` | `5` | agent loop guard |
| `LANGFUSE_SECRET_KEY`, `LANGFUSE_PROJECT_ID` | placeholders | collector |
| `OPIK_PROJECT_NAME`, `OPIK_WORKSPACE` | `banking-agent`, `default` | collector |
| `MLFLOW_EXPERIMENT_ID` | `0` | collector |
| `LMNR_PROJECT_API_KEY` | placeholder | collector |
| `*_OTLP_TRACES_ENDPOINT` | `host.docker.internal` addresses | collector, to point at remote backends |

## Repository layout

```
agent-java/            Spring Boot agent (LLM client, tools, agent loop, GenAI attributes)
agent-python/          OpenLLMetry version of the agent
collector/             OpenTelemetry Collector config: one receiver, six exporters
tools/<backend>/       How to run and use each backend
scripts/               start-backend.sh, demo-traffic.sh
docs/                  Architecture and trace diagrams (light and dark)
docker-compose.yml     Core stack: Ollama, collector, Jaeger, agents
```

## Tests

```bash
cd agent-java && mvn verify
```

Unit tests cover the tool layer: balances, unknown accounts, currency conversion and unknown tools.

## Delivered by GitHub Actions

Every push and pull request runs [`ci.yml`](.github/workflows/ci.yml):

| Job | Checks |
|---|---|
| `java-agent` | `mvn verify`: compile and unit tests |
| `python-agent` | dependency install and compile check |
| `stack-config` | `docker compose config` for all compose files, `otelcol validate` on the collector config, `shellcheck` on scripts |
| `images` | builds both agent images |

## Design decisions

- **Instrument once, export many.** The agent only knows OTLP. Adding or removing a backend is a collector change, not a code change, and no vendor SDK sits in the Java code.
- **Collector as the single exit.** Batching, retries, memory limits and credentials live in one place. Agents stay simple and backends can be swapped.
- **GenAI semantic conventions first.** Standard `gen_ai.*` attributes are understood by every backend here. Vendor keys (`langfuse.*`) are added only where they improve the UI and are harmless elsewhere.
- **Manual spans in Java, auto-instrumentation in Python.** Shows both ways to get the same trace shape and what each costs.
- **Official installs for heavy backends.** Langfuse, Opik and Laminar run from their own compose files, so the stack tracks upstream instead of a hand-copied snapshot.
- **Local LLM by default.** Ollama keeps the demo free and offline; one env change switches to OpenAI.
- **Loop guard.** `AGENT_MAX_STEPS` stops runaway tool loops and marks the span as failed.

## Limits

- Message content is recorded in span attributes. That is fine for a demo, but real banking data would need redaction in the collector (for example with the `transform` or `redaction` processor) before export.
- Small local models sometimes skip tools or call them with wrong arguments; the traces make that visible but do not fix it.
- Each backend renders the same attributes differently, and some UI features (cost, prompt links) need extra vendor attributes or configuration.
- Running all five backends at once needs a machine with plenty of RAM; start only the ones you want to compare.
- Tool data and currency rates are mock values.

## Licence

MIT, see [LICENSE](LICENSE).
