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

## Do I need all five tools?

No. Every backend is optional; use one, a few or all of them.

| Setup | What you run | What you get |
|---|---|---|
| Minimum | `docker compose up -d --build` | Agent, collector and Jaeger: full traces with no extra tool |
| One tool | Core stack + one `./scripts/start-backend.sh <name>` | Traces in Jaeger and that tool |
| Comparison | Core stack + all four backends | The same trace side by side in five tools |

- Backends that are not running do not break anything: the collector logs a retry warning for them and keeps delivering to the others.
- Only put keys in `.env` for the tools you start; leave the rest as placeholders.
- If you pick one, **MLflow** is the quickest to start (no sign-up, no key) and **Langfuse** is the most widely used for LLM apps.
- OpenLLMetry is not a backend: it is the instrumentation in the Python agent, so it works with whichever tools are running.
- Running all five at once needs a machine with plenty of RAM; start only the ones you want to compare.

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
| `AGENT_CAPTURE_CONTENT` | `true` | record prompts, answers and tool payloads on spans; `false` in production |
| `LANGFUSE_SECRET_KEY`, `LANGFUSE_PROJECT_ID` | placeholders | collector |
| `OPIK_PROJECT_NAME`, `OPIK_WORKSPACE` | `banking-agent`, `default` | collector |
| `MLFLOW_EXPERIMENT_ID` | `0` | collector |
| `LMNR_PROJECT_API_KEY` | placeholder | collector |
| `*_OTLP_TRACES_ENDPOINT` | `host.docker.internal` addresses | collector, to point at remote backends |

## Repository layout

```
agent-java/            Spring Boot agent (LLM client, tools, agent loop, GenAI attributes)
agent-python/          OpenLLMetry version of the agent
collector/             Collector configs: local (one receiver, six exporters) and production gateway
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
| `stack-config` | `docker compose config` for all compose files, `otelcol validate` on the local and production collector configs, `shellcheck` on scripts |
| `images` | builds both agent images |

## Design decisions

- **Instrument once, export many.** The agent only knows OTLP. Adding or removing a backend is a collector change, not a code change, and no vendor SDK sits in the Java code.
- **Collector as the single exit.** Batching, retries, memory limits and credentials live in one place. Agents stay simple and backends can be swapped.
- **GenAI semantic conventions first.** Standard `gen_ai.*` attributes are understood by every backend here. Vendor keys (`langfuse.*`) are added only where they improve the UI and are harmless elsewhere.
- **Manual spans in Java, auto-instrumentation in Python.** Shows both ways to get the same trace shape and what each costs.
- **Official installs for heavy backends.** Langfuse, Opik and Laminar run from their own compose files, so the stack tracks upstream instead of a hand-copied snapshot.
- **Local LLM by default.** Ollama keeps the demo free and offline; one env change switches to OpenAI.
- **Loop guard.** `AGENT_MAX_STEPS` stops runaway tool loops and marks the span as failed.

## Running in production

The local stack is built to compare tools. A production setup keeps the same idea (instrument
once with OpenTelemetry, route through collectors), but hardens every layer and usually runs
**one or two** backends, not five.

### Target architecture

```
 services (agents with OpenTelemetry SDK)
        │ OTLP, localhost or node-local
        ▼
 collector agents (DaemonSet / sidecar)        adds k8s metadata, batches, buffers
        │ OTLP over TLS
        ▼
 load-balancing collector tier                  routes all spans of a trace to one replica
        │
        ▼
 gateway collectors (Deployment, autoscaled)    redact → tail-sample → export
        ├──▶ LLM observability backend          Langfuse / Opik / MLflow / Laminar
        └──▶ existing tracing backend           Tempo, Jaeger, Datadog, ...
```

[`collector/otel-collector.prod.yaml`](collector/otel-collector.prod.yaml) is a gateway config to
start from. It is validated in CI.

### Step 1: choose the backend

| If you mainly need | Choose | Why |
|---|---|---|
| Sessions, users, prompt versions, cost per trace | **Langfuse** | Most complete LLM product analytics and prompt management |
| Systematic evaluation: datasets, experiments, LLM-as-a-judge | **Opik** | Strongest evaluation and testing workflow |
| One place for classic ML and agents | **MLflow Tracing** | Traces next to experiments, models and the registry you already run |
| Complex agents, browser agents | **Laminar** | Built for agents, records browser sessions |
| No new tool at all | **OpenLLMetry** + your APM | LLM spans land in the tracing stack the team already operates |

Self-hosted or managed: if traces contain customer data (banking, health, public sector), self-host
in your own region or use a managed offer with EU data residency and a data processing agreement.

### Step 2: instrument the services

Use the same pattern as `agent-java`: GenAI semantic-convention spans for every agent run, LLM call
and tool call. Production settings:

| Setting | Production value | Reason |
|---|---|---|
| `OTEL_SERVICE_NAME` | the service name | Groups traces per service |
| `OTEL_RESOURCE_ATTRIBUTES` | `service.version=1.4.2,deployment.environment=prod` | Compare releases, separate environments |
| `OTEL_EXPORTER_OTLP_ENDPOINT` | the node-local collector | The app never talks to a backend directly |
| `OTEL_TRACES_SAMPLER` | `parentbased_always_on` | Keep whole traces; sampling happens at the gateway |
| `AGENT_CAPTURE_CONTENT` | `false` (Java agent) | Keeps prompts, answers and tool payloads out of traces |
| `TRACELOOP_TRACE_CONTENT` | `false` (OpenLLMetry) | Same switch for the Python agent |

With content capture off, traces still show the model, timings, token counts, tool names, errors and
the full span tree, which is enough for most operational questions. Turn it on only in environments
where the data may be stored, or behind the redaction rules below.

### Step 3: deploy the collectors on Kubernetes

- Run collector **agents as a DaemonSet** (or sidecars) and **gateways as a Deployment** with an autoscaler and a PodDisruptionBudget. The OpenTelemetry Operator or the official collector Helm chart can manage both.
- Tail sampling needs all spans of a trace on the same gateway. With more than one gateway replica, add a load-balancing collector tier that routes by trace id.
- Give exporters a sending queue and retries (already in the prod config) so a backend outage does not drop data straight away.
- Watch the collectors themselves: health endpoint on `:13133`, plus their internal metrics for queue size, refused spans and failed exports.

### Step 4: run the backend for high availability

| Backend | Production components | How to deploy |
|---|---|---|
| Langfuse | Web and worker containers, PostgreSQL, ClickHouse, Redis, S3-compatible blob storage | Official Helm chart; managed PostgreSQL, ClickHouse and S3 where possible |
| Opik | Backend and frontend, MySQL, ClickHouse, Redis, S3-compatible storage | Official Helm chart |
| MLflow | Several tracking-server replicas behind an authenticating proxy, PostgreSQL backend store, S3 artifact store | Container on Kubernetes or a managed MLflow offering |
| Laminar | Backend and frontend with its databases | Its full production compose file (`docker-compose-full.yml`) or a container platform |

General rules: managed databases with backups, object storage for large payloads, at least two
replicas of every stateless service, and the backend UI behind SSO.

### Step 5: security and compliance

- **TLS everywhere**: service → collector → backend. Terminate at an ingress or set `tls` on the collector receivers.
- **Secrets** (backend API keys) in Kubernetes Secrets fed from Vault or a cloud secret manager, never in `.env` files or images.
- **PII**: content capture off by default; the prod collector also masks account numbers, card-like numbers and email addresses before export.
- **Access**: SSO for the UIs, one project per team or environment, read-only roles for most users.
- **Retention**: set trace retention in the backend (for example 30 days for full traces, longer for aggregates) to match your data policy.
- **Network policies**: only collectors may reach the backend ingestion endpoints.

### Step 6: control volume and cost

The prod config keeps what matters and samples the rest:

| Policy | Keeps |
|---|---|
| `keep-errors` | 100% of traces with an error span (failed LLM call, failed tool, max steps reached) |
| `keep-slow` | 100% of traces slower than 5 s |
| `sample-the-rest` | 10% of everything else |

Tune the percentages to your traffic and budget. Storage (mostly ClickHouse) is usually the largest
cost of a self-hosted backend.

### Step 7: alert on what users feel

Turn traces into metrics (with the collector's span-metrics connector, or the backend's own
dashboards) and alert on:

| Signal | Source | Example alert |
|---|---|---|
| Agent latency | `invoke_agent` span duration | p95 above 10 s for 10 minutes |
| Agent error rate | `invoke_agent` spans with status `ERROR` | above 2% |
| Tool failures | `execute_tool` spans with status `ERROR`, by `gen_ai.tool.name` | any tool above 5% |
| Runaway loops | `agent.max_steps_reached=true` | more than 0 per hour |
| Token usage and cost | `gen_ai.usage.input_tokens` + `output_tokens` | daily cost above budget |
| Model drift | `gen_ai.response.model` | a model version you did not deploy |

### Step 8: close the loop with evaluations

1. Collect real traces (good and bad) into a dataset in Langfuse, Opik or MLflow.
2. Run offline evaluations against that dataset in CI before releasing a new prompt or model.
3. Run online evaluations (LLM-as-a-judge) on a small sample of production traces.
4. Link scores back to traces so a bad answer leads straight to the step that caused it.

### Production checklist

- [ ] One or two backends chosen, self-hosted or with a data processing agreement
- [ ] Services emit GenAI spans with `service.version` and `deployment.environment`
- [ ] Content capture off by default, redaction in the gateway
- [ ] Collector agents and gateways deployed, autoscaled, with queues and retries
- [ ] Load-balancing tier in front of tail-sampling gateways
- [ ] Backend databases managed and backed up; UI behind SSO
- [ ] TLS on every hop; secrets from a secret manager
- [ ] Retention set to match the data policy
- [ ] Alerts on latency, errors, tool failures, loops and cost
- [ ] Evaluation datasets built from production traces and run in CI

## Limits

- Message content is recorded in span attributes by default, which is fine for the demo. For real customer data, set `AGENT_CAPTURE_CONTENT=false` and use the redaction in `otel-collector.prod.yaml` (see [Running in production](#running-in-production)).
- `otel-collector.prod.yaml` is a validated starting point, not a tested production deployment: sampling rates, queue sizes and redaction patterns must be tuned to real traffic and data.
- Small local models sometimes skip tools or call them with wrong arguments; the traces make that visible but do not fix it.
- Each backend renders the same attributes differently, and some UI features (cost, prompt links) need extra vendor attributes or configuration.
- Running all five backends at once needs a machine with plenty of RAM; start only the ones you want to compare.
- Tool data and currency rates are mock values.

## Running it on your machine

A step-by-step first run, with what you should see after each step. Answers, token counts,
ids and timings differ from run to run; the shape of the output stays the same.

### Step 1: check the prerequisites

```bash
docker --version
docker compose version
git --version
```

Expected:

```
Docker version 27.x.x, build ...
Docker Compose version v2.x.x
git version 2.x.x
```

Compose must be v2 (`docker compose`, not `docker-compose`). Give Docker at least 8 GB of RAM
(Docker Desktop: Settings > Resources).

### Step 2: clone and configure

```bash
git clone https://github.com/santoshmyakala/agent-observability-stack.git
cd agent-observability-stack
cp .env.example .env
```

Expected: a new `.env` file in the folder. Leave the placeholder keys as they are for now.

### Step 3: start the core stack

```bash
docker compose up -d --build
```

The first run takes 5 to 15 minutes: it builds the Java image and downloads the `llama3.2`
model (about 2 GB). Expected at the end:

```
 ✔ Container agent-observability-ollama-1          Healthy
 ✔ Container agent-observability-jaeger-1          Started
 ✔ Container agent-observability-otel-collector-1  Started
 ✔ Container agent-observability-ollama-pull-1     Exited
 ✔ Container agent-observability-banking-agent-1   Started
```

`ollama-pull` showing `Exited` is correct: it is a one-shot job that downloads the model.

### Step 4: check that everything is up

```bash
docker compose ps --format "table {{.Service}}\t{{.Status}}"
curl -s localhost:8080/actuator/health
curl -s localhost:13133
```

Expected:

```
SERVICE          STATUS
banking-agent    Up 1 minute
jaeger           Up 1 minute
ollama           Up 2 minutes (healthy)
otel-collector   Up 1 minute

{"status":"UP"}
{"status":"Server available", ...}
```

If the health check fails, give the agent 20 seconds to start and try again, or read
`docker compose logs banking-agent`.

### Step 5: send one request

```bash
curl -s -X POST localhost:8080/api/chat \
  -H 'Content-Type: application/json' \
  -d '{"message":"What is the balance on ACC-1001?"}'
```

Expected (the first request is slower while the model loads, up to a minute on CPU):

```json
{
  "answer": "The balance on ACC-1001 is 24,850.75 SEK.",
  "toolsUsed": ["get_account_balance"],
  "steps": 2,
  "inputTokens": 540,
  "outputTokens": 38,
  "traceId": "8a3c60f7d188f8fa79d48a391a778fa6"
}
```

The key checks: `toolsUsed` is not empty, the number matches the mock data (24850.75), and
a `traceId` is returned.

### Step 6: see the trace in Jaeger

1. Open `http://localhost:16686`.
2. Pick **Service: banking-agent**, then **Find Traces**.
3. Open the newest `invoke_agent banking-agent` trace.

Expected: a trace with about four spans, `invoke_agent`, `chat llama3.2`,
`execute_tool get_account_balance` and a second `chat llama3.2`, plus the HTTP spans from the
Spring instrumentation. Click a `chat` span to see `gen_ai.usage.input_tokens`,
`gen_ai.request.model` and the messages. You can also paste the `traceId` from step 5 into the
search box.

### Step 7: send demo traffic

```bash
./scripts/demo-traffic.sh
```

Expected: five questions with their answers, then a session id:

```
> What is the balance on ACC-1001?
{"answer":"The balance on ACC-1001 is 24,850.75 SEK.", ...}

> Show my recent transactions on ACC-1001.
...

> What is the balance on ACC-9999?
{"answer":"I couldn't find an account with the id ACC-9999.", ...}

Done. Session id: demo-1767028800
```

In Jaeger, the `ACC-9999` trace has a red `execute_tool` span: that is the deliberate tool error.

### Step 8: add the backends, one at a time

Start one backend, put its key in `.env`, restart the collector and send traffic again. That
loop is the same for each tool:

```bash
./scripts/start-backend.sh <name>
# edit .env if the tool needs a key
docker compose restart otel-collector
./scripts/demo-traffic.sh
```

| Backend | Start command | Ready after | Key to put in `.env` | Where traces appear |
|---|---|---|---|---|
| MLflow | `./scripts/start-backend.sh mlflow` | about 1 min | none (`MLFLOW_EXPERIMENT_ID=0`) | `localhost:5000` > Default experiment > Traces |
| Opik | `./scripts/start-backend.sh opik` | 3 to 5 min | none | `localhost:5173` > project `banking-agent` |
| Langfuse | `./scripts/start-backend.sh langfuse` | 2 to 3 min | `LANGFUSE_SECRET_KEY`, `LANGFUSE_PROJECT_ID` | `localhost:3000` > Tracing |
| Laminar | `./scripts/start-backend.sh laminar` | 2 to 4 min | `LMNR_PROJECT_API_KEY` | `localhost:5667` > Traces |

MLflow is the easiest first one because it needs no sign-up and no key.

Expected in each tool: five new traces named `invoke_agent banking-agent` (or `banking-agent`),
each with its LLM and tool steps, and the same `traceId` values you saw in Jaeger.

To check that the collector is delivering, watch its log while you send traffic:

```bash
docker compose logs -f otel-collector
```

A working backend shows no errors. A backend that is down or has a wrong key shows lines such as
`Exporting failed. Will retry the request after interval.` with the exporter name, for example
`otlphttp/langfuse`. That only affects that one backend.

### Step 9: run the OpenLLMetry agent

```bash
docker compose --profile python run --rm python-agent
```

Expected:

```
> What is the balance on ACC-1001?
The balance on ACC-1001 is 24,850.75 SEK.

> How much is my EUR account worth in SEK?
Your EUR account holds 1,310.20 EUR, about 15,067.30 SEK.

> What is the balance on ACC-9999?
I couldn't find that account.
```

In Jaeger and the other tools, the traces show up under the service `banking-agent-python`, with
spans created by OpenLLMetry (`banking-agent.workflow`, `openai.chat`, tool tasks).

### Step 10: take screenshots (optional)

For the portfolio, capture the same request in each tool: the Jaeger timeline, the Langfuse
trace and session view, the Opik trace, the MLflow Traces tab and the Laminar trace. Put them in
`docs/screenshots/` and link them from the side-by-side summary above.

### Stopping and cleaning up

```bash
docker compose down                                    # stop the core stack, keep the model
docker compose -f tools/mlflow/docker-compose.yml down # stop MLflow
(cd tools/langfuse/vendor && docker compose down)      # stop Langfuse
(cd tools/laminar/vendor && docker compose down)       # stop Laminar
(cd tools/opik/vendor && ./opik.sh --stop)             # stop Opik
docker compose down -v                                 # also delete the downloaded model
```

### Troubleshooting

| Symptom | Likely cause | Fix |
|---|---|---|
| `banking-agent` keeps restarting or never starts | Model still downloading | `docker compose logs ollama-pull`; wait until it exits |
| First request times out | Model loading on CPU | Send it again; later requests are faster |
| `toolsUsed` is empty and numbers look invented | Small model skipped the tool | Ask again, or switch to OpenAI in `.env` |
| Nothing in Jaeger | Agent cannot reach the collector | `docker compose logs otel-collector`; check `OTEL_EXPORTER_OTLP_ENDPOINT` |
| A backend gets nothing | Wrong key, or backend not running | Collector log shows the failing exporter; fix `.env`, restart the collector |
| Port already in use | Another app on 3000, 5000, 5173 or 8080 | Stop that app, or change the port mapping |
| MLflow returns 403 | Host check in newer MLflow | Keep `--allowed-hosts '*'` in `tools/mlflow/docker-compose.yml` |
| On Linux, backends unreachable from the collector | `host.docker.internal` not resolving | It is mapped with `host-gateway`; check the Docker version is 20.10 or newer |

## Licence

MIT, see [LICENSE](LICENSE).
