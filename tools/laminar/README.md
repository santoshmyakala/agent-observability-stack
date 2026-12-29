# Laminar

Tracing built for agents, including session recordings for browser agents.

## Run

```bash
./scripts/start-backend.sh laminar
```

1. Open `http://localhost:5667` and create a project.
2. Create a project API key and put it in `.env`:
   ```
   LMNR_PROJECT_API_KEY=...
   ```
3. `docker compose restart otel-collector`, then run `./scripts/demo-traffic.sh`.

The collector sends OTLP over gRPC to the backend on port `8001`. The auth header is
lowercase `authorization`, because the backend ignores other forms on gRPC.

## What to look at

- **Traces**: agent runs with LLM and tool spans, timings and token counts.
- **Sessions**: requests grouped by `session.id`.
- **Evaluations and labeling**: mark good and bad runs.

## Going further

Laminar's standout feature is recording browser-agent sessions. A natural next step for this
repo is a small browser agent (for example with Playwright) whose screen recording appears
next to its trace.
