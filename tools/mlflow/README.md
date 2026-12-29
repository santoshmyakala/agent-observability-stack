# MLflow Tracing

Agent tracing built into the MLflow ML platform, next to experiments, models and evaluation.

## Run

```bash
./scripts/start-backend.sh mlflow
```

Open `http://localhost:5000`, go to the **Default** experiment and open the **Traces** tab.

The server uses a SQLite backend store, which MLflow needs for OTLP trace ingestion.
To send traces to another experiment, create it in the UI and set
`MLFLOW_EXPERIMENT_ID` in `.env`, then `docker compose restart otel-collector`.

## What to look at

- Trace list with latency and status per request.
- Span tree with inputs, outputs and attributes.
- Tag or assess traces, then use them in `mlflow.genai.evaluate()` runs.

## Why it is interesting

Teams that already use MLflow for classic ML get agent traces in the same place as their
model registry and experiment runs, with no new tool to operate.
