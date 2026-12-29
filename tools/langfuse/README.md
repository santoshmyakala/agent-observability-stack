# Langfuse

All-in-one LLM engineering platform: traces, sessions, prompt management and evaluations.

## Run

```bash
./scripts/start-backend.sh langfuse
```

1. Open `http://localhost:3000`, sign up and create an organization and a project.
2. In **Project settings**, copy the project id. In **API keys**, create a key pair.
3. Put them in the root `.env`:
   ```
   LANGFUSE_SECRET_KEY=sk-lf-...
   LANGFUSE_PROJECT_ID=...
   ```
4. `docker compose restart otel-collector`, then run `./scripts/demo-traffic.sh`.

## What to look at

- **Traces**: each request is an `banking-agent` trace with agent, generation and tool observations.
- **Sessions**: requests with the same `sessionId` are grouped into one conversation.
- **Users**: filter by `demo-user`.
- **Generations**: model, token usage and latency per LLM call.

## How the data maps

The collector sends OTLP/HTTP to `/api/public/otel/v1/traces`. The agent sets
`langfuse.observation.type` (agent / generation / tool) and
`langfuse.observation.input` / `output`, so Langfuse renders proper panels
instead of raw attributes. Token counts come from `gen_ai.usage.*`.
