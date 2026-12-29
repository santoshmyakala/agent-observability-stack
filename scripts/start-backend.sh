#!/usr/bin/env bash
# Start one observability backend next to the core stack.
#
#   ./scripts/start-backend.sh langfuse|opik|mlflow|laminar
#
# Langfuse, Opik and Laminar are started from their official repos, which are
# cloned into tools/<name>/vendor (git-ignored). MLflow uses the compose file in tools/mlflow.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
NAME="${1:-}"

clone() {
  local repo="$1" dir="$2"
  if [ ! -d "$dir/.git" ]; then
    git clone --depth 1 "$repo" "$dir"
  else
    git -C "$dir" pull --ff-only
  fi
}

case "$NAME" in
  langfuse)
    DIR="$ROOT/tools/langfuse/vendor"
    clone https://github.com/langfuse/langfuse.git "$DIR"
    cd "$DIR"
    if [ ! -f .env ]; then
      # Random secrets for a local install; never reuse these in production.
      {
        echo "NEXTAUTH_SECRET=$(openssl rand -base64 32)"
        echo "SALT=$(openssl rand -base64 32)"
        echo "ENCRYPTION_KEY=$(openssl rand -hex 32)"
      } > .env
    fi
    docker compose up -d
    echo "Langfuse is starting on http://localhost:3000 (takes 2-3 minutes)."
    echo "Sign up, create a project, then put its secret key and project id in .env."
    ;;
  opik)
    DIR="$ROOT/tools/opik/vendor"
    clone https://github.com/comet-ml/opik.git "$DIR"
    cd "$DIR"
    ./opik.sh
    echo "Opik UI: http://localhost:5173"
    ;;
  mlflow)
    docker compose -f "$ROOT/tools/mlflow/docker-compose.yml" up -d
    echo "MLflow is starting on http://localhost:5000 (first start installs MLflow, about 1 minute)."
    ;;
  laminar)
    DIR="$ROOT/tools/laminar/vendor"
    clone https://github.com/lmnr-ai/lmnr.git "$DIR"
    cd "$DIR"
    docker compose up -d
    echo "Laminar UI: http://localhost:5667 . Create a project and put its API key in .env."
    ;;
  *)
    echo "Usage: $0 langfuse|opik|mlflow|laminar" >&2
    exit 1
    ;;
esac

echo "Restart the collector to pick up new keys:  docker compose restart otel-collector"
