# OpenLLMetry

OpenTelemetry instrumentation for LLM apps. Instead of being a new UI, it sends standard
OTLP traces to the monitoring tools a team already runs.

In this project it shows up twice:

1. **The Python agent** (`agent-python/`) uses the OpenLLMetry SDK (`traceloop-sdk`).
   It auto-instruments the OpenAI client, and the `@workflow` / `@task` decorators add the
   agent and tool spans, with no manual span code.
2. **Jaeger** plays the "existing monitoring tool". It knows nothing about LLMs, yet it
   shows the full agent trace because everything is plain OpenTelemetry.

## Run

```bash
docker compose up -d
docker compose --profile python run --rm python-agent
# or ask your own question:
docker compose --profile python run --rm python-agent "Convert 1000 SEK to EUR"
```

Open Jaeger at `http://localhost:16686` and pick the service `banking-agent-python`.
The same traces also reach every other backend that is running, because they all go
through the collector.

## Java vs Python

| | Java agent | Python agent |
|---|---|---|
| Instrumentation | Manual spans with the OpenTelemetry API | OpenLLMetry auto-instrumentation |
| LLM span | `chat llama3.2`, built in `LlmClient` | Created by the OpenAI instrumentation |
| Agent / tool spans | `invoke_agent`, `execute_tool` | `@workflow`, `@task` |
| Attribute style | GenAI semantic conventions | GenAI + `traceloop.*` attributes |
