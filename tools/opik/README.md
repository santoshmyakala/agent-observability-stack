# Opik

Tracing plus strong evaluation and testing features (LLM-as-a-judge metrics, datasets, experiments).

## Run

```bash
./scripts/start-backend.sh opik
```

Open `http://localhost:5173`. The local install needs no API key; traces land in
the `banking-agent` project of the `default` workspace (set `OPIK_PROJECT_NAME`
and `OPIK_WORKSPACE` in `.env` to change that).

## What to look at

- **Traces** view: span tree of agent, LLM and tool calls with timings.
- **Feedback scores**: add scores by hand or run evaluation metrics on traces.
- **Datasets & experiments**: save good and bad traces as a dataset and compare model or prompt changes.

## Evaluation idea

Export a few traces into a dataset and score them for *hallucination* (did the answer
use a number that no tool returned?). The `ACC-9999` question in the demo traffic is a good
negative case: the right answer is "account not found".
